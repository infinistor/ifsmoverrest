/*
* Copyright (c) 2021 PSPACE, inc. KSAN Development Team ksan@pspace.co.kr
* KSAN is a suite of free software: you can redistribute it and/or modify it under the terms of
* the GNU General Public License as published by the Free Software Foundation, either version 
* 3 of the License.  See LICENSE for details
*
* 본 프로그램 및 관련 소스코드, 문서 등 모든 자료는 있는 그대로 제공이 됩니다.
* KSAN 프로젝트의 개발자 및 개발사는 이 프로그램을 사용한 결과에 따른 어떠한 책임도 지지 않습니다.
* KSAN 개발팀은 사전 공지, 허락, 동의 없이 KSAN 개발에 관련된 모든 결과물에 대한 LICENSE 방식을 변경 할 권리가 있습니다.
*/
package com.pspace.ifsmover.rest.api;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileReader;
import java.io.Writer;
import java.io.IOException;
import java.util.Map;
import java.util.UUID;

import com.pspace.ifsmover.rest.ConfFiles;
import com.pspace.ifsmover.rest.RestConfig;
import com.pspace.ifsmover.rest.S3Config;
import com.pspace.ifsmover.rest.Utils;
import com.google.common.base.Strings;
import com.pspace.ifsmover.rest.PrintStack;
import com.pspace.ifsmover.rest.data.DataStart;
import com.pspace.ifsmover.rest.data.format.JsonStart;
import com.pspace.ifsmover.rest.db.DBManager;
import com.pspace.ifsmover.rest.exception.ErrCode;
import com.pspace.ifsmover.rest.exception.RestException;
import com.pspace.ifsmover.rest.repository.IfsS3;
import com.pspace.ifsmover.rest.repository.Repository;
import com.pspace.ifsmover.rest.repository.RepositoryFactory;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

public class Start extends MoverRequest {
    private static final Logger logger = LoggerFactory.getLogger(Start.class);
    private JsonStart jsonStart = null;
    private String command = null;

    private static final long JOB_ID_WAIT_MS = 60000;
    private static final long JOB_ID_POLL_MS = 100;
    private static final long JOB_ID_FILE_CLEANUP_MS = 2000;

    public Start(HttpServletRequest request, HttpServletResponse response) {
        super(request, response);
    }

    @Override
    public void process() throws RestException {
        // TODO Auto-generated method stub
        logger.info("Start ...");

        try {
            DataStart dataStart = new DataStart(request.getInputStream());
            try {
                dataStart.extract();
            } catch (Exception e) {
                throw new RestException(ErrCode.BAD_REQUEST);
            }
            
            jsonStart = dataStart.getJsonStart();

            if (jsonStart.getType().equalsIgnoreCase(Repository.SWIFT)) {
                throw new RestException(ErrCode.NOT_IMPLEMENTED);
            } else if (jsonStart.getType().equalsIgnoreCase(Repository.IFS_FILE)) {
                if (Strings.isNullOrEmpty(jsonStart.getSource().getMountPoint())) {
                    logger.error("type : file - but source config mountpoint is null or empty");
                    throw new RestException(ErrCode.BAD_REQUEST);
                }
            }

            if (Strings.isNullOrEmpty(jsonStart.getUserId())) {
                logger.error("UserId is null or empty");
                setReturnJaonError("UserId is null or empty", true);
                return;
            }
        
            // Check
            S3Config config = null;
            config = new S3Config(jsonStart.getSource().getMountPoint(),
                                  jsonStart.getSource().getEndPoint(), 
                                  jsonStart.getSource().getAccess(), 
                                  jsonStart.getSource().getSecret(), 
                                  jsonStart.getSource().getBucket(), 
                                  jsonStart.getSource().getPrefix());

            RepositoryFactory factory = new RepositoryFactory();
            Repository sourceRepository = factory.getSourceRepository(jsonStart.getType());
            sourceRepository.setConfig(config, true);
            int result = sourceRepository.check();
            if (result != 0) {
                setReturnJaonError(sourceRepository.getErrMessage(), true);
                return;
            }

            config = new S3Config(null,
                                  jsonStart.getTarget().getEndPoint(), 
                                  jsonStart.getTarget().getAccess(), 
                                  jsonStart.getTarget().getSecret(), 
                                  jsonStart.getTarget().getBucket(), 
                                  jsonStart.getTarget().getPrefix());
            IfsS3 ifsS3 = new IfsS3();
            ifsS3.setConfig(config, false);
            result = ifsS3.check();
            if (result != 0) {
                setReturnJaonError(ifsS3.getErrMessage(), true);
                return;
            }

            String uuid = UUID.randomUUID().toString();
            String sourceFileName = "source-" + uuid;
            String targetFileName = "target-" + uuid;

            printJsonStart();
            saveSourceConfFile(sourceFileName);
            saveTargetConfFile(targetFileName);

            String osName = System.getProperty("os.name").toLowerCase();
            if (osName.contains("win")) {
                command = "python ifs_mover -t=" + jsonStart.getType() + " -source=" + sourceFileName + " -target=" + targetFileName;
            } else {
                command = "./ifs_mover -t=" + jsonStart.getType() + " -source=" + sourceFileName + " -target=" + targetFileName;
            }
            
            logger.info("command : {}", command);
            File file = new File(RestConfig.getInstance().getPath());
            Process process = Runtime.getRuntime().exec(command, null, file);
            
            String jobId = waitJobId(uuid);
            // ifs_mover 는 JOB 행을 만들기 전에 설정 파일을 다 읽는다. S3 키가 평문으로 든 파일이라 바로 지운다.
            // (job 을 못 찾았어도 지운다. 남은 것은 DeleteConfigFile 이 오래된 것부터 지운다.)
            deleteConfFile(sourceFileName);
            deleteConfFile(targetFileName);
            if (jobId == null) {
                // ifs_mover 가 시작하지 못했거나 제한 시간 안에 JOB 행을 만들지 못했다. 늦게라도 만들어지면 request_id 로 찾을 수 있다.
                logger.error("ifs_mover did not create a job within {} ms (request_id : {})", JOB_ID_WAIT_MS, uuid);
                setReturnJaonError("ifs_mover did not create a job (request_id : " + uuid + ")", true);
                return;
            }
            logger.info("JobId : {}, request_id : {}", jobId, uuid);

            Map<String, Object> info = null;
            info = Utils.getDBInstance().getJobInfo(jobId);

            if (info == null) {
                logger.error("Can't find job({})", jobId);
                throw new RestException(ErrCode.BAD_REQUEST);
            }
            int jobState = (int) info.get(DBManager.JOB_TABLE_COLUMN_JOB_STATE);
            logger.info("job state : {}", info.get(DBManager.JOB_TABLE_COLUMN_JOB_STATE));
            logger.info("job error desc : {}", info.get(DBManager.JOB_TABLE_COLUMN_ERROR_DESC));
            try {
                Utils.getDBInstance().insertUserMatchJob(jsonStart.getUserId(), jobId);
            } catch (RuntimeException e) {
                // job 은 이미 돌고 있다. 사용자와 묶지 못했으니 실패로 답하고 job 번호를 남긴다(운영자가 정리).
                logger.error("job {} is running but failed to link it to user {} : {}", jobId, jsonStart.getUserId(), e.getMessage());
                setReturnJaonError("failed to register job " + jobId + " : " + e.getMessage(), true);
                return;
            }
            
            String returnJson = null;
            if (jobState == DBManager.JOB_STATE_ERROR) {
                returnJson = "{\"Result\":\"failed\", \"Message\":\"" + info.get(DBManager.JOB_TABLE_COLUMN_ERROR_DESC) + "\", \"JobId\":0}";
            } else {
                returnJson = "{\"Result\":\"success\", \"Message\":null, \"JobId\":" + jobId + "}";
            }
            response.getOutputStream().write(returnJson.getBytes());
            response.setStatus(HttpServletResponse.SC_OK);
        } catch (IOException e) {
            PrintStack.logging(logger, e);
            throw new RestException(ErrCode.INTERNAL_SERVER_ERROR);
        }
    }

    public void printJsonStart() {
        logger.info("UserId : {}", jsonStart.getUserId());
        logger.info("Type : {}", jsonStart.getType());
        logger.info("Source.mountpoint : {}", jsonStart.getSource().getMountPoint());
        logger.info("Source.endpoint : {}", jsonStart.getSource().getEndPoint());
        logger.info("Source.access : {}", jsonStart.getSource().getAccess());
        logger.info("Source.secret : {}", jsonStart.getSource().getSecret() == null ? null : "****");
        logger.info("Source.bucket : {}", jsonStart.getSource().getBucket());
        logger.info("Source.prefix : {}", jsonStart.getSource().getPrefix());
        logger.info("Source.move_size : {}", jsonStart.getSource().getMoveSize());
        logger.info("Target.endpoint : {}", jsonStart.getTarget().getEndPoint());
        logger.info("Target.access : {}", jsonStart.getTarget().getAccess());
        logger.info("Target.secret : {}", jsonStart.getTarget().getSecret() == null ? null : "****");
        logger.info("Target.bucket : {}", jsonStart.getTarget().getBucket());
        logger.info("Target.prefix : {}", jsonStart.getTarget().getPrefix());
    }
    
    public void saveSourceConfFile(String fileName) throws IOException {
        try {
            String fullPath = null;
            String path = RestConfig.getInstance().getPath();
            if (path.charAt(path.length() - 1) == '/') {
                fullPath = path + fileName;
            } else {
                fullPath = path + "/" + fileName;
            }

            Writer fileWriter = ConfFiles.ownerOnlyWriter(fullPath);
            if (jsonStart.getSource().getMountPoint() == null) {
                fileWriter.write("mountpoint=\n");
            } else {
                fileWriter.write("mountpoint=" + jsonStart.getSource().getMountPoint() + "\n");
            }
            if (jsonStart.getSource().getEndPoint() == null) {
                fileWriter.write("endpoint=\n");
            } else {
                fileWriter.write("endpoint=" + jsonStart.getSource().getEndPoint() + "\n");
            }
            if (jsonStart.getSource().getAccess() == null) {
                fileWriter.write("access=\n");
            } else {
                fileWriter.write("access=" + jsonStart.getSource().getAccess() + "\n");
            }
            if (jsonStart.getSource().getSecret() == null) {
                fileWriter.write("secret=\n");
            } else {
                fileWriter.write("secret=" + jsonStart.getSource().getSecret() + "\n");
            }
            if (jsonStart.getSource().getBucket() == null) {
                fileWriter.write("bucket=\n");
            } else {
                fileWriter.write("bucket=" + jsonStart.getSource().getBucket() + "\n");
            }
            if (jsonStart.getSource().getPrefix() == null) {
                fileWriter.write("prefix=\n");
            } else {
                fileWriter.write("prefix=" + jsonStart.getSource().getPrefix() + "\n");
            }
            if (jsonStart.getSource().getMoveSize() == null) {
                fileWriter.write("part_size=\n");
            } else {
                fileWriter.write("part_size=" + jsonStart.getSource().getMoveSize() + "\n");
            }
            
            fileWriter.close();
        } catch (IOException e) {
            throw new IOException(e);
        }
    }

    public void saveTargetConfFile(String fileName) throws IOException {
        try {
            String fullPath = null;
            String path = RestConfig.getInstance().getPath();
            if (path.charAt(path.length() - 1) == '/') {
                fullPath = path + fileName;
            } else {
                fullPath = path + "/" + fileName;
            }

            Writer fileWriter = ConfFiles.ownerOnlyWriter(fullPath);
            if (jsonStart.getTarget().getEndPoint() == null) {
                fileWriter.write("endpoint=\n");
            } else {
                fileWriter.write("endpoint=" + jsonStart.getTarget().getEndPoint() + "\n");
            }
            if (jsonStart.getTarget().getAccess() == null) {
                fileWriter.write("access=\n");
            } else {
                fileWriter.write("access=" + jsonStart.getTarget().getAccess() + "\n");
            }
            if (jsonStart.getTarget().getSecret() == null) {
                fileWriter.write("secret=\n");
            } else {
                fileWriter.write("secret=" + jsonStart.getTarget().getSecret() + "\n");
            }
            if (jsonStart.getTarget().getBucket() == null) {
                fileWriter.write("bucket=\n");
            } else {
                fileWriter.write("bucket=" + jsonStart.getTarget().getBucket() + "\n");
            }
            if (jsonStart.getTarget().getPrefix() == null) {
                fileWriter.write("prefix=\n");
            } else {
                fileWriter.write("prefix=" + jsonStart.getTarget().getPrefix() + "\n");
            }

            fileWriter.close();
        } catch (IOException e) {
            throw new IOException(e);
        }
    }

    private void deleteConfFile(String fileName) {
        File file = new File(RestConfig.getInstance().getPath(), fileName);
        if (file.exists() && !file.delete()) {
            logger.warn("failed to delete config file : {}", file.getPath());
        }
    }

    // ifs_mover 가 JOB 행을 만들 때까지 기다려 job_id 를 얻는다.
    // - 새 ifs_mover 는 JOB.request_id 에 uuid 를 넣는다. DB 에서 찾는다.
    // - 옛 ifs_mover 는 .jobId<uuid> 파일만 쓴다. 파일도 같이 본다.
    // ifs_mover 가 행을 만들기 전에 죽으면 끝없이 기다리지 않도록 제한 시간을 둔다.
    // DB 조회가 실패해도 포기하지 않고 계속 다시 본다. 새 DB 라 JOB 테이블이 아직 없거나(ifs_mover 가 곧 만든다)
    // DB 가 잠깐 끊긴 경우도 실패하기 때문이다. 옛 ifs_mover(request_id 열 없음)면 계속 실패하고 파일로 찾는다.
    private String waitJobId(String uuid) throws IOException {
        File file = new File(RestConfig.getInstance().getPath() + "/.jobId" + uuid);
        long deadline = System.currentTimeMillis() + JOB_ID_WAIT_MS;
        String lastDbError = null;

        while (true) {
            String jobId = readJobIdFile(file);
            if (jobId != null) {
                return jobId;
            }

            try {
                jobId = Utils.getDBInstance().findJobIdByRequestId(uuid);
                if (jobId != null) {
                    removeJobIdFileWhenWritten(file);
                    return jobId;
                }
            } catch (Exception e) {
                if (lastDbError == null) {
                    logger.warn("can't find job by request_id({}) yet, keep trying with job id file : {}", uuid, e.getMessage());
                }
                lastDbError = e.getMessage();
            }

            if (System.currentTimeMillis() >= deadline) {
                if (lastDbError != null) {
                    logger.error("last error of finding job by request_id({}) : {}", uuid, lastDbError);
                }
                return null;
            }
            sleep(JOB_ID_POLL_MS);
        }
    }

    // 파일이 있고 숫자 job_id 가 다 써져 있을 때만 읽고 지운다. 옛 ifs_mover 는 파일을 만든 뒤 내용을 쓰므로 빈 파일일 수 있다.
    private String readJobIdFile(File file) throws IOException {
        if (!file.exists()) {
            return null;
        }

        String line;
        try (BufferedReader br = new BufferedReader(new FileReader(file))) {
            line = br.readLine();
        } catch (FileNotFoundException e) {
            return null;
        }

        if (line == null || !line.trim().matches("[0-9]+")) {
            return null;
        }
        file.delete();
        return line.trim();
    }

    // DB 로 먼저 찾았을 때, ifs_mover 가 INSERT 직후 쓰는 .jobId 파일이 남지 않게 잠깐 기다렸다 지운다.
    private void removeJobIdFileWhenWritten(File file) throws IOException {
        long deadline = System.currentTimeMillis() + JOB_ID_FILE_CLEANUP_MS;
        while (System.currentTimeMillis() < deadline) {
            if (file.exists()) {
                file.delete();
                return;
            }
            sleep(JOB_ID_POLL_MS);
        }
    }

    private void sleep(long ms) throws IOException {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException(e);
        }
    }
}

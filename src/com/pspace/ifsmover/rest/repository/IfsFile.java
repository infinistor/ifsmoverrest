/*
* Copyright (c) 2021 PSPACE, inc. KSAN Development Team ksan@pspace.co.kr
* ifsmover is a suite of free software: you can redistribute it and/or modify it under the terms of
* the GNU General Public License as published by the Free Software Foundation, either version 
* 3 of the License.  See LICENSE for details
*
* 본 프로그램 및 관련 소스코드, 문서 등 모든 자료는 있는 그대로 제공이 됩니다.
* KSAN 프로젝트의 개발자 및 개발사는 이 프로그램을 사용한 결과에 따른 어떠한 책임도 지지 않습니다.
* KSAN 개발팀은 사전 공지, 허락, 동의 없이 KSAN 개발에 관련된 모든 결과물에 대한 LICENSE 방식을 변경 할 권리가 있습니다.
*/
package com.pspace.ifsmover.rest.repository;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;

import com.google.common.base.Strings;
import com.pspace.ifsmover.rest.RestConfig;
import com.pspace.ifsmover.rest.S3Config;
import com.pspace.ifsmover.rest.exception.ErrCode;
import com.pspace.ifsmover.rest.exception.RestException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class IfsFile implements Repository {
    private static final Logger logger = LoggerFactory.getLogger(IfsFile.class);
    private S3Config config;
    private boolean isSource;
	private String errCode;
	private String errMessage;
    private String path;

    @Override
    public String getErrCode() {
        return errCode;
    }

    @Override
    public String getErrMessage() {
        return errMessage;
    }

    @Override
    public void setConfig(S3Config config, boolean isSource) {
        this.config = config;
        this.isSource = isSource;
    }

    @Override
    public int check() throws RestException {
        path = moverPath(config.getMountPoint(), config.getPrefix());
        checkAllowed(path);

        File dir = new File(path);
        if (dir.exists()) {
            if (!dir.isDirectory()) {
                errCode = "";
                errMessage = "mountpoint(" + path + ") is not directory.";
                return FILE_PATH_NOT_DIR;
            }
        } else {
            errCode = "";
            errMessage = "mountpoint is not exist. - " + path;
            return FILE_PATH_NOT_EXIST;
        }
        return NO_ERROR;
    }

    // ifs_mover 가 실제로 읽는 경로. ifs_mover 의 Config.configure() 와 같은 규칙이어야 한다.
    // 그냥 이어 붙이면 여기서 검사한 경로(/data + 2 = /data2)와 ifs_mover 가 읽는 경로(/data/2)가 달라진다.
    static String moverPath(String mountPoint, String prefix) {
        String mount = Strings.nullToEmpty(mountPoint);
        if (!mount.isEmpty() && !mount.endsWith("/")) {
            mount += "/";
        }
        String sub = Strings.nullToEmpty(prefix);
        for (int i = 0; i < 2 && sub.startsWith("/"); i++) {
            sub = sub.substring(1);
        }
        if (sub.endsWith("/")) {
            sub = sub.substring(0, sub.length() - 1);
        }
        return mount + sub;
    }

    // allowed-file-roots 안의 경로만 받는다. 거부할 때는 그 경로가 있는지 없는지 드러나지 않게 늘 같은 답을 한다.
    private static void checkAllowed(String path) throws RestException {
        if (!isAllowed(path)) {
            logger.warn("source path is not in allowed-file-roots : {}", path);
            throw new RestException(ErrCode.SOURCE_PATH_NOT_ALLOWED);
        }
    }

    private static boolean isAllowed(String path) {
        // ifs_mover 는 경로의 \ 를 / 로 바꿔 읽는다. Linux 에서는 이름에 쓸 수 있는 글자라 검사한 경로와 읽는 경로가 달라진다.
        if (File.separatorChar == '/' && path.indexOf('\\') >= 0) {
            return false;
        }
        try {
            Path real = Paths.get(path);
            // 상대 경로는 ifs_mover 와 이 프로그램의 실행 디렉터리가 달라 다른 곳을 가리킨다.
            if (!real.isAbsolute()) {
                return false;
            }
            for (Path name : real) {
                if (name.toString().equals("..")) {
                    return false;
                }
            }
            // 심볼릭 링크를 풀어서 비교한다. 없는 경로는 있는 상위 디렉터리로 판단한다.
            while (!Files.exists(real)) {
                real = real.getParent();
                if (real == null) {
                    return false;
                }
            }
            real = real.toRealPath();
            for (Path root : RestConfig.getInstance().getAllowedFileRoots()) {
                // Path.startsWith 는 디렉터리 이름 단위로 비교한다(/data 는 /data2 를 통과시키지 않는다).
                if (real.startsWith(root)) {
                    return true;
                }
            }
            return false;
        } catch (IOException | InvalidPathException e) {
            return false;
        }
    }
}

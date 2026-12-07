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

package com.pspace.ifsmover.rest;

import java.io.File;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Start·Rerun·Check 가 ifsmover-path 에 만든 source-<uuid>·target-<uuid> 설정 파일(S3 키가 평문)을 지운다.
 * Start 는 job 이 만들어지면 바로 지우고, 여기서는 남은 것 중 오래된 것만 지운다(ifs_mover 가 아직 읽기 전인 파일은 두려고).
 */
public class DeleteConfigFile implements Runnable {
    private static final Logger logger = LoggerFactory.getLogger(DeleteConfigFile.class);
    private static final long MIN_AGE_MS = 60L * 60 * 1000;

    @Override
    public void run() {
        try {
            File[] files = new File(RestConfig.getInstance().getPath()).listFiles();
            if (files == null) {
                return;
            }
            long now = System.currentTimeMillis();
            for (File file : files) {
                String name = file.getName();
                if ((name.startsWith("source-") || name.startsWith("target-")) && now - file.lastModified() > MIN_AGE_MS) {
                    logger.info("delete config file : {}", file.getAbsolutePath());
                    if (!file.delete()) {
                        logger.warn("failed to delete config file : {}", file.getAbsolutePath());
                    }
                }
            }
        } catch (RuntimeException e) {
            // 예약 작업은 예외가 나면 다시 돌지 않으므로 여기서 막는다.
            logger.error("delete config files failed : {}", e.getMessage());
        }
    }
}

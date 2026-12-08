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
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import com.pspace.ifsmover.rest.handler.GW;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class Main {

    private static ScheduledExecutorService serviceEmptyTrash = null;
    private static final Logger logger = LoggerFactory.getLogger(Main.class);
    public static void main(String[] args) throws Exception {
        // java -jar ifsmoverRest.jar --version (예전 -v 도 받는다)
        if (args.length == 1 && (args[0].equals("--version") || args[0].equals("-v"))) {
            System.out.println(Version.line());
            System.exit(0);
        }

        findIfsMover();
        serviceEmptyTrash = Executors.newSingleThreadScheduledExecutor();
        serviceEmptyTrash.scheduleAtFixedRate(new DeleteConfigFile(), 10, 10, TimeUnit.MINUTES);

        logger.info("ifsmoverRest Start ... {}", Version.line());
        GW gw = new GW();
        int exitCode = 0;
        try {
            gw.init();
            gw.start();
            gw.join();
        } catch (Exception e) {
            // 포트를 이미 쓰고 있는 등 시작하지 못한 경우다.
            PrintStack.logging(logger, e);
            System.err.println("ifsmoverRest failed : " + e);
            exitCode = 1;
        } finally {
            try {
                gw.stop();
            } catch (Exception e) {
                PrintStack.logging(logger, e);
            }
            serviceEmptyTrash.shutdownNow();
        }
        // 예전에는 여기서 main 만 끝나고, 설정 파일 정리 스케줄러 스레드 때문에 JVM 이 포트도 열지 않은 채 남아 있었다.
        logger.info("ifsmoverRest exit ({})", exitCode);
        System.exit(exitCode);
    }

    private static void findIfsMover() {
        File file = new File(RestConfig.getInstance().getPath() + "/ifs_mover");
        if (!file.exists()) {
            System.out.println();
            System.out.println("Can't find ifs_mover");
            System.out.println("ifsmover path : " + RestConfig.getInstance().getPath());
            System.out.println("Check /usr/local/pspace/etc/moverrest/ifsmoverRest.conf - ifsmover_path");
            System.exit(-1);
        }
    }
}

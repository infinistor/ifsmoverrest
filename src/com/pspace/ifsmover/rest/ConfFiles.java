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
package com.pspace.ifsmover.rest;

import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** ifs_mover 에 넘기는 설정 파일과 요청 본문 로그에서 S3 secret 을 지키는 도구. */
public final class ConfFiles {
    // "Secret":"..." (대소문자 무시, 값 안의 \" 포함)
    private static final Pattern JSON_SECRET = Pattern.compile("(\"secret\"\\s*:\\s*\")((?:[^\"\\\\]|\\\\.)*)(\")", Pattern.CASE_INSENSITIVE);

    private ConfFiles() {
    }

    /**
     * 주인만 읽고 쓸 수 있는(600) 새 파일을 연다. source-·target- 설정 파일에는 S3 키가 평문으로 들어간다.
     * (예전에는 umask 그대로 644 라 서버의 다른 계정이 읽을 수 있었다.)
     */
    public static Writer ownerOnlyWriter(String fullPath) throws IOException {
        Path path = Paths.get(fullPath);
        Files.deleteIfExists(path);
        if (FileSystems.getDefault().supportedFileAttributeViews().contains("posix")) {
            Files.createFile(path, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        } else {
            Files.createFile(path);
        }
        return Files.newBufferedWriter(path, StandardCharsets.UTF_8);
    }

    /**
     * 설정 파일에 key=value 한 줄을 쓴다. ifs_mover 는 java.util.Properties 로 읽으므로 그 형식에 맞춰 이스케이프한다.
     * 그대로 쓰면 값 끝의 \ 가 다음 줄을 이어 붙이고, 줄바꿈이 다른 설정을 만들고, ASCII 가 아닌 글자는 깨진다.
     */
    public static void writeProperty(Writer writer, String key, String value) throws IOException {
        StringBuilder line = new StringBuilder(key).append('=');
        String v = value == null ? "" : value;
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            if (c == '\\' || (c == ' ' && i == 0)) {
                line.append('\\').append(c);
            } else if (c < 0x20 || c > 0x7e) {
                line.append(String.format("\\u%04X", (int) c));
            } else {
                line.append(c);
            }
        }
        writer.write(line.append('\n').toString());
    }

    /** 로그에 남길 요청 본문. "Secret" 값은 **** 로 바꾼다. */
    public static String maskSecrets(String json) {
        if (json == null) {
            return null;
        }
        Matcher m = JSON_SECRET.matcher(json);
        return m.replaceAll("$1****$3");
    }
}

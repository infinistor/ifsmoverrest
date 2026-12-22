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

import static java.util.Objects.requireNonNull;

import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Properties;

import com.google.common.base.Strings;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class RestConfig {
    private static final String SYSTEM_CONFIG_KEY = "configure";
    private static final String CONFIG_FILE = "/usr/local/pspace/etc/moverrest/ifsmoverRest.conf";
    private static final String ENDPOINT = "endpoint";
    private static final String SECURE_ENDPOINT = "secure-endpoint";
    private static final String API_KEY = "api-key";
    private static final int API_KEY_MIN_LENGTH = 32;
    private static final String ALLOWED_FILE_ROOTS = "allowed-file-roots";
    private static final String KEYSTORE_PATH = "keystore-path";
    private static final String KEYSTORE_PASSWORD = "keystore-password";
    private static final String JETTY_MAX_IDLE_TIMEOUT = "jettyMaxIdleTimeout";
    private static final String IFSMOVER_PATH = "ifsmover-path";
    private static final String DB_REPOSITORY = "db_repository";
    private static final String DB_HOST = "db_host";
    private static final String DB_NAME = "db_name";
    private static final String DB_PORT = "db_port";
    private static final String DB_USER = "db_user";
    private static final String DB_PASSWORD = "db_password";
    private static final String DB_POOL_SIZE = "db_pool_size";
    public static final String MARIADB = "mariadb";
    public static final String POSTGRESQL = "postgresql";
    public static final String SQLITEDB = "sqlite";

    private static final String LOG_CONFIG_MUST_CONTAIN = "config file must contain: ";

    private Properties properties;
    private static final Logger logger = LoggerFactory.getLogger(RestConfig.class);
    private URI endpoint;
	private URI secureEndpoint;
    private byte[] apiKey;
    private List<Path> allowedFileRoots;
    private String keystorePath;
    private String keystorePassword;
    private long jettyMaxIdleTimeout;
    private String ifsmoverPath;
    private static String dbRepository;
    private String dbHost;
	private String database;
	private String dbPort;
	private String dbUser;
	private String dbPass;
	private int dbPoolSize;
    
    public static RestConfig getInstance() {
        return LazyHolder.INSTANCE;
    }

    private static class LazyHolder {
        private static RestConfig INSTANCE = new RestConfig();
    }

    private RestConfig() {
        String path = System.getProperty(SYSTEM_CONFIG_KEY);
		if (path == null) {
			path = CONFIG_FILE;
		}

        properties = new Properties();
        try (InputStream myis = new FileInputStream(path)) {
            properties.load(myis);
        } catch (FileNotFoundException e) {
            throw new IllegalArgumentException("Properties file is not exist.");
        } catch (IOException e) {
            throw new IllegalArgumentException("Properties file load is failed.");
        }

        try {
            configure();
        } catch (URISyntaxException e) {
            PrintStack.logging(logger, e);
            throw new IllegalArgumentException("Properties file load is fail");
        }
    }

    // 접속 정보(db_host 등)가 필요한 DB 인지. sqlite 는 파일이라 필요 없다.
    private static boolean isServerDb(String dbRepository) {
        return dbRepository.equalsIgnoreCase(MARIADB) || dbRepository.equalsIgnoreCase(POSTGRESQL);
    }

    public void configure() throws URISyntaxException {
        String endpoint = properties.getProperty(ENDPOINT);
		String secureEndpoint = properties.getProperty(SECURE_ENDPOINT);
		if (Strings.isNullOrEmpty(endpoint) && Strings.isNullOrEmpty(secureEndpoint)) {
			throw new IllegalArgumentException(
					"Properties file must contain: " +
                    ENDPOINT + " or " +
                    SECURE_ENDPOINT);
		}

		if (!Strings.isNullOrEmpty(endpoint)) {
			this.endpoint = requireNonNull(new URI(endpoint));
		}

		if (!Strings.isNullOrEmpty(secureEndpoint)) {
			this.secureEndpoint = requireNonNull(new URI(secureEndpoint));
		}

        this.apiKey = parseApiKey(properties.getProperty(API_KEY));
        this.allowedFileRoots = parseAllowedFileRoots(properties.getProperty(ALLOWED_FILE_ROOTS));

        this.keystorePath = properties.getProperty(KEYSTORE_PATH);
		this.keystorePassword = properties.getProperty(KEYSTORE_PASSWORD);

        String strJettyMaxIdleTimeout = properties.getProperty(JETTY_MAX_IDLE_TIMEOUT);
        if (strJettyMaxIdleTimeout == null) {
            jettyMaxIdleTimeout = 30000;
        } else {
            jettyMaxIdleTimeout = Long.parseLong(strJettyMaxIdleTimeout);
        }

        ifsmoverPath = properties.getProperty(IFSMOVER_PATH);
        if (Strings.isNullOrEmpty(ifsmoverPath)) {
            throw new IllegalArgumentException("Configuration file ifsmover-path is not exist.");
        }

        dbRepository = properties.getProperty(DB_REPOSITORY);
        dbHost = properties.getProperty(DB_HOST);
        if (dbRepository == null) {
            if (dbHost == null) {
                throw new IllegalArgumentException(LOG_CONFIG_MUST_CONTAIN + DB_HOST);
            }
        } else {
            if (isServerDb(dbRepository)) {
                if (dbHost == null) {
                    throw new IllegalArgumentException(LOG_CONFIG_MUST_CONTAIN + DB_HOST);
                }
            }
        }

        database = properties.getProperty(DB_NAME);
        if (dbRepository == null) {
            if (database == null) {
                throw new IllegalArgumentException(LOG_CONFIG_MUST_CONTAIN + DB_NAME);
            }
        } else {
            if (isServerDb(dbRepository)) {
                if (database == null) {
                    throw new IllegalArgumentException(LOG_CONFIG_MUST_CONTAIN + DB_NAME);
                }
            }
        }

        dbPort = properties.getProperty(DB_PORT);
        if (dbRepository == null) {
            if (dbPort == null) {
                throw new IllegalArgumentException(LOG_CONFIG_MUST_CONTAIN + DB_PORT);
            }
        } else {
            if (isServerDb(dbRepository)) {
                if (dbPort == null) {
                    throw new IllegalArgumentException(LOG_CONFIG_MUST_CONTAIN + DB_PORT);
                }
            }
        }

        dbUser = properties.getProperty(DB_USER);
        if (dbRepository == null) {
            if (dbUser == null) {
                throw new IllegalArgumentException(LOG_CONFIG_MUST_CONTAIN + DB_USER);
            }
        } else {
            if (isServerDb(dbRepository)) {
                if (dbUser == null) {
                    throw new IllegalArgumentException(LOG_CONFIG_MUST_CONTAIN + DB_USER);
                }
            }
        }

        dbPass = properties.getProperty(DB_PASSWORD);
        if (dbRepository == null) {
            if (dbPass == null) {
                throw new IllegalArgumentException(LOG_CONFIG_MUST_CONTAIN + DB_PASSWORD);
            }
        } else {
            if (isServerDb(dbRepository)) {
                if (dbPass == null) {
                    throw new IllegalArgumentException(LOG_CONFIG_MUST_CONTAIN + DB_PASSWORD);
                }
            }
        }

        String dbPoolSize = properties.getProperty(DB_POOL_SIZE);
        if (dbRepository == null) {
            if (dbPoolSize == null) {
                throw new IllegalArgumentException(LOG_CONFIG_MUST_CONTAIN + DB_POOL_SIZE);
            } else {
                this.dbPoolSize = Integer.parseInt(dbPoolSize);
            }
        } else {
            if (isServerDb(dbRepository)) {
                if (dbPoolSize == null) {
                    throw new IllegalArgumentException(LOG_CONFIG_MUST_CONTAIN + DB_POOL_SIZE);
                } else {
                    this.dbPoolSize = Integer.parseInt(dbPoolSize);
                }
            }
        }

        if (dbRepository == null) {
            dbRepository = MARIADB;
        }
    }

    // 키가 없으면 누구나 이관 작업을 시작할 수 있다. 빠뜨린 채 뜨지 않도록 기동을 거부한다.
    private static byte[] parseApiKey(String value) {
        if (Strings.isNullOrEmpty(value)) {
            throw new IllegalArgumentException(LOG_CONFIG_MUST_CONTAIN + API_KEY);
        }
        // 값 뒤에 붙은 공백처럼 헤더로 보낼 수 없는 글자가 있으면 모든 요청이 401 이 된다. 원인을 알 수 있게 여기서 알린다.
        if (value.length() < API_KEY_MIN_LENGTH || !value.chars().allMatch(c -> c > 0x20 && c < 0x7f)) {
            throw new IllegalArgumentException(API_KEY + " must be at least " + API_KEY_MIN_LENGTH
                    + " printable ASCII characters without spaces");
        }
        return value.getBytes(StandardCharsets.US_ASCII);
    }

    // 비어 있으면 빈 목록이고, file 원본을 모두 거부한다. 틀린 항목은 조용히 넘기지 않고 기동을 거부한다.
    private static List<Path> parseAllowedFileRoots(String value) {
        List<Path> roots = new ArrayList<>();
        for (String item : Strings.nullToEmpty(value).split(",")) {
            String root = item.trim();
            if (root.isEmpty()) {
                continue;
            }
            try {
                Path path = Paths.get(root);
                if (!path.isAbsolute()) {
                    throw new IllegalArgumentException(ALLOWED_FILE_ROOTS + " must be absolute path : " + root);
                }
                path = path.toRealPath();
                if (!Files.isDirectory(path)) {
                    throw new IllegalArgumentException(ALLOWED_FILE_ROOTS + " is not directory : " + root);
                }
                roots.add(path);
            } catch (IOException | InvalidPathException e) {
                throw new IllegalArgumentException(ALLOWED_FILE_ROOTS + " can't be used : " + root, e);
            }
        }
        return Collections.unmodifiableList(roots);
    }

    /** 요청이 보낸 키가 맞는지. 어디까지 맞았는지 응답 시간으로 드러나지 않게 비교한다. */
    public boolean isValidApiKey(String key) {
        return key != null && MessageDigest.isEqual(apiKey, key.getBytes(StandardCharsets.UTF_8));
    }

    /** file 원본으로 쓸 수 있는 디렉터리(심볼릭 링크를 푼 실제 경로). 비어 있으면 file 원본을 받지 않는다. */
    public List<Path> getAllowedFileRoots() {
        return allowedFileRoots;
    }

    public URI getEndpoint() {
		return this.endpoint;
	}
	
	public URI getSecureEndpoint() {
		return this.secureEndpoint;
	}

    public String getKeystorePath() {
        if (Strings.isNullOrEmpty(keystorePath)) {
            return null;
        }
        return this.keystorePath;
    }

    public String getKeystorePassword() {
        if (Strings.isNullOrEmpty(keystorePassword)) {
            return null;
        }
        return this.keystorePassword;
    }

    public long getJettyMaxIdleTimeout() {
        return jettyMaxIdleTimeout;
    }

    public String getPath() {
        return ifsmoverPath;
    }

    public static String getDBRepository() {
        return dbRepository;
    }

    public String getDbHost() {
        return dbHost;
    }

    public String getDatabase() {
        return database;
    }

    public String getDbPort() {
        return dbPort;
    }

    public String getDbUser() {
        return dbUser;
    }

    public String getDbPass() {
        return dbPass;
    }

    public int getDbPoolSize() {
        return dbPoolSize;
    }
}

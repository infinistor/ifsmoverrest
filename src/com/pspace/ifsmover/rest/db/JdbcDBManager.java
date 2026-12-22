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
package com.pspace.ifsmover.rest.db;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.pspace.ifsmover.rest.RestConfig;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

/**
 * DBManager 의 JDBC 구현. MariaDB·PostgreSQL·SQLite 가 같은 SQL 을 쓰고, 테이블 정의·접속·end 따옴표만 DB 마다 다르다.
 *
 * - 테이블 이름은 ifs_mover 와 같이 따옴표 없이 쓴다(JOB, UserMatchJob). PostgreSQL 은 소문자로 바꾼다.
 * - 모든 값은 바인딩한다. (예전 MariaDB·Sqlite 구현은 URL 의 userId·jobId 를 SQL 에 이어 붙여 SQL 인젝션이 됐다.)
 * - 실패는 RestDbException 으로 알린다.
 */
public class JdbcDBManager implements DBManager {
    private static final Logger logger = LoggerFactory.getLogger(JdbcDBManager.class);

    public static final String MARIADB = "mariadb";
    public static final String POSTGRESQL = "postgresql";
    public static final String SQLITE = "sqlite";

    // 접속·응답 대기에 상한을 둔다. socketTimeout 이 없으면 응답 없는 연결을 끝없이 기다리고, Hikari 의 연결 추가
    // 스레드(1개)가 멈춰 풀이 비면 재시작 전까지 회복하지 못한다. 이 프로그램의 질의는 모두 짧다.
    private static final int CONNECT_TIMEOUT_SEC = 10;
    private static final int SOCKET_TIMEOUT_SEC = 60;
    private static final String SQLITE_FILE = "/ifs-mover.db";

    private final String repository;
    private HikariDataSource ds;

    private interface RowReader<T> {
        T read(ResultSet rs) throws SQLException;
    }

    private interface Work<T> {
        T run(Connection conn) throws SQLException;
    }

    public JdbcDBManager(String repository) {
        if (!MARIADB.equalsIgnoreCase(repository) && !POSTGRESQL.equalsIgnoreCase(repository) && !SQLITE.equalsIgnoreCase(repository)) {
            throw new IllegalArgumentException("unknown db_repository : " + repository);
        }
        this.repository = repository.toLowerCase();
    }

    // ---------------------------------------------------------------------------------------------
    // DB 마다 다른 것
    // ---------------------------------------------------------------------------------------------

    private String endColumn() {
        return MARIADB.equals(repository) ? "`end`" : "\"end\"";
    }

    private HikariConfig poolConfig(String host, String port, String dbName, String user, String password, int poolSize) throws SQLException {
        HikariConfig config = new HikariConfig();
        if (MARIADB.equals(repository)) {
            config.setJdbcUrl("jdbc:mariadb://" + host + ":" + port + "/" + dbName
                    + "?createDatabaseIfNotExist=true&useUnicode=true&characterEncoding=utf8"
                    + "&connectTimeout=" + (CONNECT_TIMEOUT_SEC * 1000) + "&socketTimeout=" + (SOCKET_TIMEOUT_SEC * 1000));
            config.setDriverClassName("org.mariadb.jdbc.Driver");
            config.setUsername(user);
            config.setPassword(password);
        } else if (POSTGRESQL.equals(repository)) {
            createPostgresDatabaseIfMissing(host, port, dbName, user, password);
            config.setJdbcUrl(postgresUrl(host, port, dbName));
            config.setDriverClassName("org.postgresql.Driver");
            config.setUsername(user);
            config.setPassword(password);
        } else {
            // ifs_mover 를 실행하는 디렉터리(ifsmover-path)의 파일. ifs_mover 와 같은 파일을 연다.
            config.setJdbcUrl("jdbc:sqlite:" + RestConfig.getInstance().getPath() + SQLITE_FILE);
            config.setDriverClassName("org.sqlite.JDBC");
            config.addDataSourceProperty("journal_mode", "WAL");
            config.addDataSourceProperty("busy_timeout", String.valueOf(SOCKET_TIMEOUT_SEC * 1000));
            config.addDataSourceProperty("transaction_mode", "IMMEDIATE");
        }
        int size = poolSize > 0 ? poolSize : 5;
        config.setMaximumPoolSize(size);
        config.setMinimumIdle(size);
        config.setPoolName("ifsmoverRest");
        // 시작할 때 첫 접속이 실패해도 30초까지 다시 해 본다(DB 재시작, pgbouncer 가 실패를 잠깐 기억하는 동안 등).
        config.setInitializationFailTimeout(30000);
        return config;
    }

    private static String postgresUrl(String host, String port, String dbName) {
        return "jdbc:postgresql://" + host + ":" + port + "/" + dbName
                + "?connectTimeout=" + CONNECT_TIMEOUT_SEC + "&loginTimeout=" + CONNECT_TIMEOUT_SEC
                + "&socketTimeout=" + SOCKET_TIMEOUT_SEC + "&tcpKeepAlive=true&ApplicationName=ifsmoverRest";
    }

    // MariaDB 의 createDatabaseIfNotExist 와 같은 동작. 관리용 DB(postgres)에 붙어 pg_database 로 확인하고 없으면 만든다.
    // 대상 DB 에 접속해 보고 "DB 없음"(3D000)을 기다리는 방식은 pgbouncer 를 거치면 맞지 않는다. pgbouncer 는 실패를
    // 잠깐 기억했다가(server_login_retry) 자기 오류로 돌려주기 때문이다.
    // 관리용 DB 에 붙지 못하면(권한 등) 확인을 건너뛴다. DB 가 없으면 이어지는 접속에서 실패한다.
    private static void createPostgresDatabaseIfMissing(String host, String port, String dbName, String user, String password) throws SQLException {
        try {
            // 한 jar 로 묶을 때 드라이버 등록 파일(META-INF/services)이 다른 드라이버 것과 겹칠 수 있어 직접 올린다.
            Class.forName("org.postgresql.Driver");
        } catch (ClassNotFoundException e) {
            throw new SQLException("postgresql driver not found", e);
        }
        if (dbName.indexOf('"') >= 0) {
            throw new SQLException("invalid database name : " + dbName);
        }
        Properties props = new Properties();
        props.setProperty("user", user);
        props.setProperty("password", password);
        try (Connection conn = DriverManager.getConnection(postgresUrl(host, port, "postgres"), props)) {
            try (PreparedStatement pstmt = conn.prepareStatement("SELECT COUNT(*) FROM pg_database WHERE datname = ?")) {
                pstmt.setString(1, dbName);
                try (ResultSet rs = pstmt.executeQuery()) {
                    if (rs.next() && rs.getLong(1) > 0) {
                        return;
                    }
                }
            }
            logger.info("database {} does not exist, creating it", dbName);
            try (Statement stmt = conn.createStatement()) {
                stmt.execute("CREATE DATABASE \"" + dbName + "\"");
            }
        } catch (SQLException e) {
            logger.warn("cannot check database {} through postgres : {}", dbName, e.getMessage());
        }
    }

    private String createUserMatchJobTableSql() {
        if (MARIADB.equals(repository)) {
            return "CREATE TABLE IF NOT EXISTS `UserMatchJob` ("
                    + "`match_id` INT NOT NULL AUTO_INCREMENT,"
                    + "`user_id` TEXT,"
                    + "`job_id` INT NOT NULL,"
                    + "PRIMARY KEY(`match_id`)) ENGINE=InnoDB DEFAULT CHARSET=utf8";
        } else if (POSTGRESQL.equals(repository)) {
            return "CREATE TABLE IF NOT EXISTS UserMatchJob ("
                    + "match_id INTEGER GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,"
                    + "user_id TEXT,"
                    + "job_id INTEGER NOT NULL)";
        }
        return "CREATE TABLE IF NOT EXISTS UserMatchJob ("
                + "match_id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + "user_id TEXT,"
                + "job_id INTEGER NOT NULL)";
    }

    // ---------------------------------------------------------------------------------------------
    // 도구
    // ---------------------------------------------------------------------------------------------

    // URL 경로에서 온 job_id. 숫자가 아니면 그런 job 은 없다.
    private static Integer jobIdNumber(String jobId) {
        if (jobId == null) {
            return null;
        }
        try {
            return Integer.valueOf(jobId.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static void bind(PreparedStatement pstmt, Object... params) throws SQLException {
        for (int i = 0; i < params.length; i++) {
            if (params[i] == null) {
                pstmt.setNull(i + 1, java.sql.Types.VARCHAR);
            } else {
                pstmt.setObject(i + 1, params[i]);
            }
        }
    }

    private <T> T withConnection(String operation, Work<T> work) {
        try (Connection conn = ds.getConnection()) {
            return work.run(conn);
        } catch (SQLException e) {
            throw new RestDbException(operation, e);
        }
    }

    private <T> T queryOne(String operation, String sql, RowReader<T> reader, Object... params) {
        return withConnection(operation, conn -> {
            try (PreparedStatement pstmt = conn.prepareStatement(sql)) {
                bind(pstmt, params);
                try (ResultSet rs = pstmt.executeQuery()) {
                    return rs.next() ? reader.read(rs) : null;
                }
            }
        });
    }

    private void update(String operation, String sql, Object... params) {
        withConnection(operation, conn -> {
            try (PreparedStatement pstmt = conn.prepareStatement(sql)) {
                bind(pstmt, params);
                return pstmt.executeUpdate();
            }
        });
    }

    // ---------------------------------------------------------------------------------------------
    // DBManager
    // ---------------------------------------------------------------------------------------------

    @Override
    public void init(String dbUrl, String dbPort, String dbName, String userName, String passwd, int poolSize) {
        try {
            ds = new HikariDataSource(poolConfig(dbUrl, dbPort, dbName, userName, passwd, poolSize));
        } catch (SQLException | RuntimeException e) {
            throw new RestDbException("connect to " + repository, e);
        }
        withConnection("create UserMatchJob table", conn -> {
            try (Statement stmt = conn.createStatement()) {
                stmt.execute(createUserMatchJobTableSql());
            }
            return null;
        });
        logger.info("db : {}", repository);
    }

    @Override
    public Map<String, Object> getJobInfo(String jobId) {
        Integer id = jobIdNumber(jobId);
        if (id == null) {
            return null;
        }
        return queryOne("getJobInfo", "SELECT job_state, job_type, error_desc FROM JOB WHERE job_id = ?", rs -> {
            Map<String, Object> info = new HashMap<String, Object>();
            info.put(JOB_TABLE_COLUMN_JOB_STATE, rs.getInt(1));
            String type = rs.getString(2);
            info.put(JOB_TABLE_COLUMN_JOB_TYPE, type == null ? null : type.trim());
            info.put(JOB_TABLE_COLUMN_ERROR_DESC, rs.getString(3));
            return info;
        }, id);
    }

    @Override
    public String findJobIdByRequestId(String requestId) {
        Long id = queryOne("findJobIdByRequestId", "SELECT job_id FROM JOB WHERE request_id = ? ORDER BY job_id DESC", rs -> rs.getLong(1), requestId);
        return id == null ? null : String.valueOf(id);
    }

    @Override
    public void insertUserMatchJob(String userId, String jobId) {
        Integer id = jobIdNumber(jobId);
        if (id == null) {
            throw new IllegalArgumentException("job_id is not a number : " + jobId);
        }
        update("insertUserMatchJob", "INSERT INTO UserMatchJob (user_id, job_id) VALUES (?, ?)", userId, id);
    }

    @Override
    public int getUserMatchJob(String userId, String jobId) {
        Integer id = jobIdNumber(jobId);
        if (id == null) {
            return 0;
        }
        Integer matchId = queryOne("getUserMatchJob", "SELECT match_id FROM UserMatchJob WHERE user_id = ? AND job_id = ?", rs -> rs.getInt(1), userId, id);
        return matchId == null ? 0 : matchId;
    }

    @Override
    public void deleteUserMatchJob(long matchId) {
        update("deleteUserMatchJob", "DELETE FROM UserMatchJob WHERE match_id = ?", matchId);
    }

    private String statusSql() {
        return "SELECT A.job_id, A.job_state, A.job_type, A.source_point, A.target_point, A.objects_count, A.objects_size,"
                + " A.moved_objects_count, A.moved_objects_size, A.failed_count, A.failed_size, A.skip_objects_count, A.skip_objects_size,"
                + " A.delete_objects_count, A.delete_objects_size, A.start, A." + endColumn() + ", A.error_desc"
                + " FROM JOB A INNER JOIN UserMatchJob B ON A.job_id = B.job_id WHERE B.user_id = ?";
    }

    // 값의 Java 타입을 DB 와 상관없이 맞춘다(SQLite 는 작은 정수를 Integer 로 돌려준다). 행이 없으면 null.
    // params 의 첫 값은 user_id 다.
    private List<HashMap<String, Object>> statusQuery(String where, Object... params) {
        // JOB 표는 ifs_mover 가 처음 job 을 만들 때 생긴다. 그 전에 조회하면 오류가 아니라 "job 없음"이어야 하므로,
        // 이 사용자로 등록된 job 이 없으면 JOB 을 읽지 않는다.
        if (queryOne("status", "SELECT 1 FROM UserMatchJob WHERE user_id = ? LIMIT 1", rs -> rs.getInt(1), params[0]) == null) {
            return null;
        }
        String sql = statusSql() + where;
        return withConnection("status", conn -> {
            List<HashMap<String, Object>> list = null;
            try (PreparedStatement pstmt = conn.prepareStatement(sql)) {
                bind(pstmt, params);
                try (ResultSet rs = pstmt.executeQuery()) {
                    while (rs.next()) {
                        if (list == null) {
                            list = new ArrayList<HashMap<String, Object>>();
                        }
                        HashMap<String, Object> m = new HashMap<String, Object>();
                        m.put(JOB_TABLE_COLUMN_JOB_ID, rs.getInt(1));
                        m.put(JOB_TABLE_COLUMN_JOB_STATE, rs.getInt(2));
                        String type = rs.getString(3);
                        m.put(JOB_TABLE_COLUMN_JOB_TYPE, type == null ? null : type.trim());
                        m.put(JOB_TABLE_COLUMN_SOURCE_POINT, rs.getString(4));
                        m.put(JOB_TABLE_COLUMN_TARGET_POINT, rs.getString(5));
                        m.put(JOB_TABLE_COLUMN_OBJECTS_COUNT, rs.getLong(6));
                        m.put(JOB_TABLE_COLUMN_OBJECTS_SIZE, rs.getLong(7));
                        m.put(JOB_TABLE_COLUMN_MOVED_OBJECTS_COUNT, rs.getLong(8));
                        m.put(JOB_TABLE_COLUMN_MOVED_OBJECTS_SIZE, rs.getLong(9));
                        m.put(JOB_TABLE_COLUMN_FAILED_COUNT, rs.getLong(10));
                        m.put(JOB_TABLE_COLUMN_FAILED_SIZE, rs.getLong(11));
                        m.put(JOB_TABLE_COLUMN_SKIP_OBJECTS_COUNT, rs.getLong(12));
                        m.put(JOB_TABLE_COLUMN_SKIP_OBJECTS_SIZE, rs.getLong(13));
                        m.put(JOB_TABLE_COLUMN_DELETE_OBJECT_COUNT, rs.getLong(14));
                        m.put(JOB_TABLE_COLUMN_DELETE_OBJECT_SIZE, rs.getLong(15));
                        m.put(JOB_TABLE_COLUMN_START, rs.getString(16));
                        m.put(JOB_TABLE_COLUMN_END, rs.getString(17));
                        m.put(JOB_TABLE_COLUMN_ERROR_DESC, rs.getString(18));
                        list.add(m);
                    }
                }
            }
            return list;
        });
    }

    @Override
    public List<HashMap<String, Object>> status(String userId) {
        return statusQuery(" ORDER BY A.job_id", userId);
    }

    @Override
    public List<HashMap<String, Object>> status(String userId, String jobId) {
        Integer id = jobIdNumber(jobId);
        if (id == null) {
            return null;
        }
        return statusQuery(" AND A.job_id = ?", userId, id);
    }

    @Override
    public List<HashMap<String, Object>> status(String userId, String srcBucket, String dstBucket) {
        return statusQuery(" AND A.source_point LIKE ? AND A.target_point LIKE ? ORDER BY A.job_id", userId, "%" + srcBucket + "%", "%" + dstBucket + "%");
    }

    @Override
    public List<HashMap<String, Object>> statusSrcBucket(String userId, String srcBucket) {
        return statusQuery(" AND A.source_point LIKE ? ORDER BY A.job_id", userId, "%" + srcBucket + "%");
    }

    @Override
    public List<HashMap<String, Object>> statusDstBucket(String userId, String dstBucket) {
        return statusQuery(" AND A.target_point LIKE ? ORDER BY A.job_id", userId, "%" + dstBucket + "%");
    }
}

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

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * ifsmoverRest 의 저장소. JOB 은 ifs_mover 가 만들고 여기서는 읽기만 한다. UserMatchJob(사용자 ↔ job)은 여기서 만든다.
 *
 * 모든 메서드는 DB 가 실패하면 RestDbException 을 던진다. "없음"은 null·0 으로 알리고, DB 오류를 그런 값으로 바꾸지 않는다.
 * (예전 구현은 DB 오류를 로그로만 남기고 "job 없음"과 같은 값을 돌려줘서, Status 가 "No Jobs" 로 답하거나
 *  Stop·Remove 의 사용자 확인이 엉뚱하게 됐다.)
 */
public interface DBManager {
    public static final String JOB_TABLE_COLUMN_JOB_ID = "job_id";
    public static final String JOB_TABLE_COLUMN_JOB_STATE = "job_state";
    public static final String JOB_TABLE_COLUMN_JOB_TYPE = "job_type";
    public static final String JOB_TABLE_COLUMN_SOURCE_POINT = "source_point";
    public static final String JOB_TABLE_COLUMN_TARGET_POINT = "target_point";
    public static final String JOB_TABLE_COLUMN_OBJECTS_COUNT = "objects_count";
    public static final String JOB_TABLE_COLUMN_OBJECTS_SIZE = "objects_size";
    public static final String JOB_TABLE_COLUMN_MOVED_OBJECTS_COUNT = "moved_objects_count";
    public static final String JOB_TABLE_COLUMN_MOVED_OBJECTS_SIZE = "moved_objects_size";
    public static final String JOB_TABLE_COLUMN_FAILED_COUNT = "failed_count";
    public static final String JOB_TABLE_COLUMN_FAILED_SIZE = "failed_size";
    public static final String JOB_TABLE_COLUMN_SKIP_OBJECTS_COUNT = "skip_objects_count";
    public static final String JOB_TABLE_COLUMN_SKIP_OBJECTS_SIZE = "skip_objects_size";
    public static final String JOB_TABLE_COLUMN_DELETE_OBJECT_COUNT = "delete_objects_count";
    public static final String JOB_TABLE_COLUMN_DELETE_OBJECT_SIZE = "delete_objects_size";
    public static final String JOB_TABLE_COLUMN_START = "start";
    public static final String JOB_TABLE_COLUMN_END = "end";
    public static final String JOB_TABLE_COLUMN_ERROR_DESC = "error_desc";

    public static final int JOB_STATE_INIT = 0;
    public static final int JOB_STATE_MOVE = 1;
    public static final int JOB_STATE_COMPLETE = 4;
    public static final int JOB_STATE_STOP = 5;
    public static final int JOB_STATE_REMOVE = 6;
    public static final int JOB_STATE_RERUN_INIT = 7;
    public static final int JOB_STATE_RERUN_MOVE = 8;
    public static final int JOB_STATE_ERROR = 10;

    public void init(String dbUrl, String dbPort, String dbName, String userName, String passwd, int poolSize);
    /** job_state, job_type, error_desc. job 이 없으면 null. */
    public Map<String, Object> getJobInfo(String jobId);
    /** Start 가 만든 요청 uuid 로 job_id 를 찾는다. 아직 없으면 null. */
    public String findJobIdByRequestId(String requestId);
    public void insertUserMatchJob(String userId, String jobId);
    /** 그 사용자의 job 이면 match_id(1 이상), 아니면 0. */
    public int getUserMatchJob(String userId, String jobId);
    public void deleteUserMatchJob(long matchId);
    /** 행이 없으면 null. */
    public List<HashMap<String, Object>> status(String userId);
    public List<HashMap<String, Object>> status(String userId, String jobId);
    public List<HashMap<String, Object>> status(String userId, String srcBucket, String dstBucket);
    public List<HashMap<String, Object>> statusSrcBucket(String userId, String srcBucket);
    public List<HashMap<String, Object>> statusDstBucket(String userId, String dstBucket);
}

# IfsMoverRest

> **보안 안내**: 0.2.0 이하(V0.1.5 포함)에는 인증 없이 이관 작업을 시작할 수 있는 취약점이 있습니다. **0.2.1 이상으로 올리세요.** 올리는 방법은 [0.2.0 이하에서 올릴 때](#020-이하에서-올릴-때)에 있습니다.

## 개요

### 용도
* [IfsMover](https://github.com/infinistor/ifsmover)를 구동하기 위한 REST Server.

### 전제 조건
* [IfsMover](https://github.com/infinistor/ifsmover)가 설치되어 있어야 합니다. 같은 시기의 버전을 같이 배포하세요.
  * ifsmoverRest는 Start한 job을 JOB 테이블의 request_id로 찾습니다. 예전 IfsMover(request_id를 쓰지 않음)와도 동작하지만 `.jobId` 파일로만 찾습니다.
* ifsmoverRest와 IfsMover는 같은 DB를 씁니다. 두 conf 파일의 db 설정이 같아야 합니다.


### API
* 모든 요청에 `X-Api-Key` 헤더가 있어야 합니다. 값은 conf 파일의 `api-key`입니다. 없거나 틀리면 HTTP 401입니다. 아래 예시의 `$API_KEY`는 이 키입니다.
* Type이 `file`이면 conf 파일의 `allowed-file-roots` 아래 디렉터리만 원본으로 쓸 수 있습니다. 그 밖의 경로, `..`이 든 경로, (Linux에서) `\`가 든 경로는 HTTP 403입니다.
* Source·Target 값에 줄바꿈 같은 제어 문자가 있으면 HTTP 400입니다.
* UserId는 임의의 문자열입니다. 
* ifsmoverRest의 모든 동작은 UserId로 구분됩니다.
* UserId는 사용자가 관리합니다.
* Stop, Rerun, Remove는 그 UserId로 Start한 job에만 됩니다. 다른 UserId이면 `"Message":"Not exist userId and jobId"`로 실패합니다.
* URL의 JobId는 숫자여야 합니다. 숫자가 아니면 HTTP 400입니다.
* DB 오류는 HTTP 500으로 답합니다("job 없음"과 구분됩니다).
* 요청의 Secret은 로그(요청 본문 포함)에 `****`로 남습니다.

#### Check
type, source, target 정보에 대한 검사 결과를 리턴합니다.

* URL : /api/Check
* Request

``` bash
{
    "Type":"string",    // file, s3, swift
    "Source":{
        "Mountpoint":"string",
        "Endpoint":"string",
        "Access":"string",
        "Secret":"string",
        "Bucket":"string",
        "Prefix":"string",
        "Move_size":"string"
    },
    "Target":{
        "Endpoint":"string",
        "Access":"string",
        "Secret":"string",
        "Bucket":"string",
        "Prefix":"string"
    }
}
```

* Return

``` bash
{
    "Result":"string",// success, failed
    "Message":"string"
}
```

* Test
``` bash
curl -H "X-Api-Key: $API_KEY" -H "Content-Type:application/json" "http://localhost:7123/api/Check" -d "{\"Type\":\"s3\", \"Source\":{\"Mountpoint\":null, \"Endpoint\":\"http://localhost:8080\", \"Access\":\"your_access_key\", \"Secret\":\"your_secret_key\", \"Bucket\":\"mover-test-source\", \"Prefix\":null, \"Move_size\":null}, \"Target\":{\"Endpoint\":\"http://localhost:8080\", \"Access\":\"your_access_key\", \"Secret\":\"your_secret_key\", \"Bucket\":\"mover-test-target-01\", \"Prefix\":\"05-18-001\"}}"
```

#### Start
ifsmover를 실행합니다. -check 옵션으로 먼저 수행한 후에 에러가 없으면 job을 수행하고 그렇지 않으면 failed를 리턴합니다.
* ifs_mover가 job을 만들 때까지 최대 60초 기다립니다. 그 안에 만들어지지 않으면 failed를 리턴하고, Message에 request_id를 넣습니다(늦게 만들어진 job은 JOB 테이블의 request_id로 찾을 수 있습니다).
* ifs_mover에 넘기는 설정 파일(source-`uuid`, target-`uuid`, S3 키가 들어 있음)은 주인만 읽을 수 있게(600) 만들고, job이 만들어지면 바로 지웁니다. Rerun이 만든 파일은 1시간이 지나면 지웁니다(10분마다 확인).

* URL : /api/Start
* Request

``` bash
{
    "UserId":"string",
    "Type":"string",    // file, s3
    "Source":{
        "Mountpoint":"string",
        "Endpoint":"string",
        "Access":"string",
        "Secret":"string",
        "Bucket":"string",
        "Prefix":"string",
        "Move_size":"string"
    },
    "Target":{
        "Endpoint":"string",
        "Access":"string",
        "Secret":"string",
        "Bucket":"string",
        "Prefix":"string"
    }
}
```

* Return

``` bash
{
    "Result":"string",  // success, failed
    "Message":"string",
    "JobId":0
}
```

* Test
``` bash
curl -H "X-Api-Key: $API_KEY" -H "Content-Type:application/json" "http://localhost:7123/api/Start" -d "{\"UserId\":\"1234\", \"Type\":\"s3\", \"Source\":{\"Mountpoint\":null, \"Endpoint\":\"http://localhost:8080\", \"Access\":\"your_access_key\", \"Secret\":\"your_secret_key\", \"Bucket\":\"mover-test-source\", \"Prefix\":null, \"Move_size\":null}, \"Target\":{\"Endpoint\":\"http://localhost:8080\", \"Access\":\"your_access_key\", \"Secret\":\"your_secret_key\", \"Bucket\":\"mover-test-target-01\", \"Prefix\":\"05-18-001\"}}"
```


#### Stop
UserId와 JobId에 해당하는 작업을 중지 시킵니다.

* URL : /api/Stop/{UserId}/{JobId}
* Return

``` bash
{
    "Result":"string",// success, failed
    "Message":"string"
}
```

* test
``` bash
curl -H "X-Api-Key: $API_KEY" http://localhost:7123/api/Stop/1234/1
```


#### Rerun
UserId와 JobId에 해당하는 작업을 다시 수행합니다. JobId에 해당하는 작업이 진행 중이면 강제로 종료하고 다시 시작합니다.

* URL : /api/Rerun/{UserId}/{JobId}
* Request

``` bash
{
    "Source":{
        "Mountpoint":"string",
        "Endpoint":"string",
        "Access":"string",
        "Secret":"string",
        "Bucket":"string",
        "Prefix":"string",
        "Move_size":"string"
    },
    "Target":{
        "Endpoint":"string",
        "Access":"string",
        "Secret":"string",
        "Bucket":"string",
        "Prefix":"string"
    }
}
```

* Return

``` bash
{
    "Result":"string",// success, failed
    "Message":"string"
}
```

* Test
``` bash
curl -H "X-Api-Key: $API_KEY" -H "Content-Type:application/json" "http://localhost:7123/api/Rerun/1234/1" -d "{\"Source\":{\"Mountpoint\":null, \"Endpoint\":\"http://localhost:8080\", \"Access\":\"your_access_key\", \"Secret\":\"your_secret_key\", \"Bucket\":\"mover-test-source\", \"Prefix\":null, \"Move_size\":null}, \"Target\":{\"Endpoint\":\"http://localhost:9090\", \"Access\":\"your_access_key\", \"Secret\":\"your_secret_key\", \"Bucket\":\"mover-test-target-01\", \"Prefix\":\"05-18-001\"}}"
```


#### Remove
UserId와 JobId에 해당하는 작업을 삭제합니다. 진행 중인 작업은 삭제할 수 없습니다. 먼저 Stop을 한 후에 Remove를 해야 합니다.

* URL : /api/Remove/{UserId}/{JobId}
* Return

``` bash
{
    "Result":"string",// success, failed
    "Message":"string"
}
```

* Test
``` bash
curl -H "X-Api-Key: $API_KEY" "http://localhost:7123/api/Remove/1234/1"
```


#### Status
UserId에 해당하는 모든 Job에 대한 진행 정보를 가져옵니다.

* URL : /api/Status/{UserId} -> 해당 UserId에 대한 모든 Job Status
* URL : /api/Status/{UserId}?JobId=1&SrcBucket=bucket1&DstBucket=bucket2

* Request

* Return

``` bash
{
    "Result":"string", // success, failed
    "Message":null,
    "Items":[
        {
            "JobId":0,
            "Status":"string",
            "Source":"string",
            "Target":"string",
            "StartTime":"string",
            "EndTime":"string",
            "ErrorDesc":"string",
            "TotalCount":0,
            "TotalSize":"string",
            "MovedCount":0,
            "MovedSize":"string",
            "SkippedCount":0,
            "SkippedSize":"string",
            "FailedCount":0,
            "FailedSize":"string",
            "Progress":"string"
        },
    ]
}
// Status
    INIT
    MOVE
    COMPLETE
    STOP
    RERUN INIT
    RERUN MOVE
    ERROR
```

* Test
``` bash // 1234 유저에 대한 모든 Job Status
curl -H "X-Api-Key: $API_KEY" "http://localhost:7123/api/Status/1234"
```
``` bash // 1234 유저에 대한 JobId=4인 Job Status
curl -H "X-Api-Key: $API_KEY" "http://localhost:7123/api/Status/1234?JobId=4"
```
``` bash // 1234 유저에 대한 SrcBucket=bucket인 Job Status
curl -H "X-Api-Key: $API_KEY" "http://localhost:7123/api/Status/1234?SrcBucket=bucket"
```
``` bash // 1234 유저에 대한 DstBucket=bucket인 Job Status
curl -H "X-Api-Key: $API_KEY" "http://localhost:7123/api/Status/1234?DstBucket=bucket"
```
``` bash // 1234 유저에 대한 SrcBucket=bucket1, DstBucket=bucket2인 Job Status
curl -H "X-Api-Key: $API_KEY" "http://localhost:7123/api/Status/1234?SrcBucket=bucket1&DstBucket=bucket2"
```

### 구동 환경
* JDK 11+
* DB : MariaDB 10.5+, PostgreSQL 10+, SQLite(jar에 포함) 중 하나. IfsMover와 같은 DB.

## conf 파일
* 위치 : `-Dconfigure=`로 준 파일 (없으면 /usr/local/pspace/etc/moverrest/ifsmoverRest.conf)

| 키 | 설명 |
|---|---|
| endpoint | http 주소. 예: `http://127.0.0.1:7123`(같은 서버에서만 호출) |
| secure-endpoint | https 주소. 쓰지 않으면 비워 둡니다. 호출할 때는 인증서에 적힌 이름으로 접속해야 합니다(다르면 HTTP 400 `Invalid SNI`) |
| keystore-path | https 인증서(.jks) 위치 |
| keystore-password | 인증서 암호 |
| api-key | (필수) 요청의 `X-Api-Key` 헤더로 받을 키. 공백 없는 ASCII 32자 이상. 없으면 기동하지 않습니다 |
| allowed-file-roots | Type이 `file`인 원본으로 쓸 수 있는 디렉터리. 절대 경로, 쉼표로 구분. 비우면 file 원본을 모두 거부합니다. 없는 디렉터리를 적으면 기동하지 않습니다 |
| jettyMaxIdleTimeout | (선택) 연결 유휴 시간 ms, 기본 30000 |
| ifsmover-path | IfsMover(ifs_mover)가 설치된 디렉터리. Start한 job의 설정 파일도 여기에 만들고, sqlite DB 파일(ifs-mover.db)도 여기 것을 씁니다 |
| db_repository | `mariadb`, `postgresql`, `sqlite` 중 하나. IfsMover와 같아야 합니다 |
| db_host, db_port, db_name, db_user, db_password, db_pool_size | mariadb·postgresql 일 때 DB 접속 정보. IfsMover와 같아야 합니다 |

* 값 뒤에 공백이나 주석을 붙이면 값의 일부가 됩니다. 주석은 `#`으로 시작하는 줄에만 씁니다.

```sh
endpoint=http://127.0.0.1:7123
secure-endpoint=
keystore-path=
keystore-password=
api-key=<openssl rand -hex 32 로 만든 값>
allowed-file-roots=
ifsmover-path=/usr/local/pspace/bin/ifsmover
db_repository=postgresql
db_host=127.0.0.1
db_port=5432
db_name=ifsmover
db_user=ifsmover
db_password=password
db_pool_size=5
```

## 보안
ifsmoverRest는 서버의 파일과 S3 데이터를 요청에 적힌 S3로 보냅니다. 허가하지 않은 사람이 호출하지 못하게 해야 합니다.

* **API 키** : `openssl rand -hex 32`로 만들어 `api-key`에 넣습니다. conf 파일은 주인만 읽게 합니다(`chmod 600 etc/ifsmoverRest.conf`). 키가 새면 바꾸고 재시작합니다.
* **주소** : 기본값 `127.0.0.1`은 같은 서버에서만 호출할 수 있습니다. 다른 서버에서 호출하려면 https(`secure-endpoint`)를 쓰고, 방화벽으로 호출하는 서버만 접속하게 하세요. http로 열면 같은 망에서 API 키와 S3 키를 엿볼 수 있고, 시작할 때 로그에 경고를 남깁니다.
* **파일 원본** : `allowed-file-roots`에는 옮길 데이터가 있는 디렉터리만 넣습니다. IfsMover는 그 안의 심볼릭 링크 파일이 가리키는 내용을 옮기고, 파일 이름의 `\`를 `/`로 바꿔 읽습니다. 그래서 허가하지 않은 사용자가 파일이나 링크를 만들 수 있는 디렉터리를 넣으면 바깥 파일이 나갈 수 있습니다.

### 0.2.0 이하에서 올릴 때
0.2.0 이하는 인증 없이 이관 작업을 시작할 수 있는 취약점이 있습니다. 0.2.1 이상으로 올리세요.

1. conf 파일에 `api-key`를 넣습니다. 없으면 기동하지 않습니다.
2. file 원본을 쓰면 `allowed-file-roots`를 넣습니다.
3. ifsmoverRest를 올린 **다음에** 호출하는 프로그램이 `X-Api-Key` 헤더를 보내게 합니다. 0.2.0 이하는 받은 헤더를 로그에 그대로 남깁니다.
4. `endpoint`는 쓰던 값이 그대로 유지됩니다. `0.0.0.0`이면 밖에 열어야 하는지 확인하세요.
5. V0.1.5 이하에서 올리면 conf 파일의 위치도 확인합니다. V0.1.5는 실행한 디렉터리의 `etc/ifsmoverRest.conf`를 읽었습니다. 지금은 `start.sh`로 띄우면 설치 디렉터리의 `etc/ifsmoverRest.conf`를 읽고, 직접 띄우면서 `-Dconfigure`를 주지 않으면 `/usr/local/pspace/etc/moverrest/ifsmoverRest.conf`를 읽습니다.

## 버전 확인
```sh
# java -jar lib/ifsmoverRest.jar --version
ifsmoverRest 0.2.1 (commit 0d0cd74, built 2026-12-07T19:30:00+09:00)
```
* `-v` 도 같습니다. 시작할 때 로그에도 같은 줄을 남깁니다.
* 버전은 pom.xml 의 `<version>` 입니다. 배포할 때 이 값을 올립니다.
* commit 은 빌드한 git 커밋입니다. 커밋하지 않은 변경이 있는 채로 빌드하면 `-dirty` 가 붙습니다. git 저장소가 아닌 곳에서 빌드하면 `unknown` 입니다.

## How to Get Started
<kbd>git clone https://github.com/infinistor/ifsmoverrest.git</kbd>

## How to Build

### Maven 설치
* Maven이 설치되어 있는지 확인해야 합니다.

* <kbd>mvn -v</kbd> 로 설치되어 있는지 확인하세요.

* 설치가 되어 있지 않으면 다음 명령어로 설치를 해야 합니다. <br> 
<kbd>sudo apt install maven</kbd>

### Build

* pom.xml 파일이 있는 위치에서 <kbd>mvn package</kbd> 명령어를 입력하시면 빌드가 되고, 빌드가 완료되면 target이라는 폴더에 ifsmoverRest.jar가 생성됩니다.


## How to Use (빌드한 경우)

* 설치 디렉터리(아래 `<설치 디렉터리>`, 예: /usr/local/pspace/bin/ifsmoverRest)를 정하고 아래처럼 복사합니다.

| 소스 | 설치 위치 |
|---|---|
| target/ifsmoverRest.jar | `<설치 디렉터리>`/lib/ifsmoverRest.jar |
| src/com/pspace/ifsmover/rest/script/start.sh | `<설치 디렉터리>`/start.sh |
| src/com/pspace/ifsmover/rest/script/stop.sh | `<설치 디렉터리>`/stop.sh |
| src/com/pspace/ifsmover/rest/script/ifsmoverRest.conf | `<설치 디렉터리>`/etc/ifsmoverRest.conf |
| src/com/pspace/ifsmover/rest/script/ifsmoverRestLog.xml | `<설치 디렉터리>`/etc/ifsmoverRestLog.xml |

```bash
# cd <설치 디렉터리>
# mkdir -p etc lib log
# chmod +x start.sh stop.sh
```

* etc/ifsmoverRest.conf에 설정을 입력합니다. 설정 항목은 본 문서의 "conf 파일"을 참고하세요.

* 시작과 정지

```bash
# ./start.sh          # 어느 디렉터리에서 실행해도 됩니다. 예: /usr/local/pspace/bin/ifsmoverRest/start.sh
ifsmoverRest started (pid 12345)
# ./stop.sh
ifsmoverRest stopped (pid 12345)
```

* start.sh·stop.sh 는 자기가 있는 디렉터리를 기준으로 etc/, lib/, log/ 를 찾습니다. 설치 디렉터리를 옮겨도 스크립트를 고칠 필요가 없습니다.
* 로그는 `<설치 디렉터리>`/log/ 에 남습니다(ifsmoverRest.log, 콘솔 출력은 console.log). console.log 에는 기동 실패·JVM 오류만 남고, 띄울 때 10MB 를 넘었으면 console.log.1 로 넘기고 새로 씁니다(앞의 console.log.1 은 지워집니다). ifsmoverRestLog.xml 의 로그 위치는 start.sh 가 넘기는 값을 쓰고, start.sh 없이 띄우면 /var/log/infinistor/moverrest 입니다.
* 프로세스 번호는 `<설치 디렉터리>`/ifsmoverRest.pid 에 남습니다. 이미 떠 있으면 start.sh 는 다시 띄우지 않습니다.
* 포트를 이미 쓰고 있는 등으로 시작하지 못하면 start.sh 가 실패로 끝나고 log/console.log 에 원인을 남깁니다.
* stop.sh 는 30초 동안 끝나기를 기다리고, 그래도 남아 있으면 강제로 끝냅니다. ifsmoverRest 가 띄운 ifs_mover job 은 따로 도는 프로세스라 멈추지 않습니다.
* JVM 옵션은 `JAVA_OPTS` 로 줍니다. 예: `JAVA_OPTS="-Xmx1g" ./start.sh`
* script/ifsmoverRest.sh 는 /usr/local/pspace 아래 고정 경로를 쓰는 예전 스크립트입니다.


## How to Use (배포판의 경우)

* 아래 배포판 페이지의 "Asset" 항목을 펼쳐서 ifsmoverRest-x.x.x.tar.gz 파일 링크를 미리 복사하세요.
  * 배포판 페이지 : https://github.com/infinistor/ifsmoverrest/releases

* 배포판을 다운로드하고 압축을 풀어 설치합니다.

```bash
# mkdir /usr/local/pspace
# mkdir /usr/local/pspace/bin
# cd /usr/local/pspace/bin
# wget "https://github.com/infinistor/ifsmoverrest/releases/download/V0.x.x/ifsmoverRest-0.x.x.tar.gz"
# tar -xvf ifsmoverRest-0.x.x.tar.gz
# mv ifsmoverRest-0.x.x ifsmoverRest
```

* 설치 경로로 이동합니다. <br>
<kbd> cd /usr/local/pspace/bin/ifsmoverRest </kbd>

* /usr/local/pspace/bin/ifsmoverRest/etc/ifsmoverRest.conf에 ifsmoverRest 설정 정보를 입력합니다.

* 설정 항목은 본 문서의 "conf 파일"을 참고하세요. `api-key`를 넣지 않으면 기동하지 않습니다.

* 시작은 <kbd>./start.sh</kbd>, 정지는 <kbd>./stop.sh</kbd>입니다. 0.1.5 이하 배포판의 `ifsmoverRest.sh`는 들어 있지 않습니다.

#!/bin/sh
# ifsmoverRest 를 띄운다.
#
# 이 스크립트가 있는 디렉터리(설치 디렉터리)를 기준으로 아래를 쓴다. 어느 디렉터리에서 실행해도 된다.
#   etc/ifsmoverRest.conf     설정
#   etc/ifsmoverRestLog.xml   로그 설정
#   lib/ifsmoverRest.jar      실행 파일
#   log/                      로그 (ifsmoverRest.log, console.log)
#                             console.log 는 띄울 때 10MB 를 넘었으면 console.log.1 로 넘기고 새로 쓴다.
#                             돌고 있는 동안에는 기동 실패·JVM 오류 말고는 쓰이지 않는다(로그는 ifsmoverRest.log).
#   ifsmoverRest.pid          실행 중인 프로세스 번호 (stop.sh 가 읽는다)
#
# JVM 옵션은 JAVA_OPTS 로 준다. 예) JAVA_OPTS="-Xmx1g" ./start.sh

cd "$(dirname "$0")" || exit 1
BASE=$(pwd)
JAR="$BASE/lib/ifsmoverRest.jar"
PID_FILE="$BASE/ifsmoverRest.pid"

# pid 파일의 프로세스가 이 설치 디렉터리의 ifsmoverRest 인지 본다(pid 가 다른 프로세스에 다시 쓰였을 수 있다).
is_running() {
    [ -f "$PID_FILE" ] || return 1
    pid=$(cat "$PID_FILE")
    [ -n "$pid" ] && [ -r "/proc/$pid/cmdline" ] && tr '\0' ' ' < "/proc/$pid/cmdline" | grep -qF "$JAR"
}

if is_running; then
    echo "ifsmoverRest is already running (pid $(cat "$PID_FILE"))"
    exit 1
fi

for f in etc/ifsmoverRest.conf etc/ifsmoverRestLog.xml lib/ifsmoverRest.jar; do
    if [ ! -f "$f" ]; then
        echo "not found : $BASE/$f"
        exit 1
    fi
done
mkdir -p log

# console.log 가 끝없이 커지지 않게 한다. 앞의 console.log.1 은 지워진다.
CONSOLE_LOG="$BASE/log/console.log"
CONSOLE_LOG_MAX=10485760
if [ -f "$CONSOLE_LOG" ] && [ "$(wc -c < "$CONSOLE_LOG")" -gt $CONSOLE_LOG_MAX ]; then
    mv -f "$CONSOLE_LOG" "$CONSOLE_LOG.1"
fi

# ifsmoverrest.log.dir : ifsmoverRestLog.xml 이 로그 디렉터리로 쓴다(xml 에 값을 적었으면 그 값이 우선).
nohup java $JAVA_OPTS \
    -Dconfigure="$BASE/etc/ifsmoverRest.conf" \
    -Dlogback.configurationFile="$BASE/etc/ifsmoverRestLog.xml" \
    -Difsmoverrest.log.dir="$BASE/log" \
    -jar "$JAR" >> "$CONSOLE_LOG" 2>&1 &
echo $! > "$PID_FILE"

# 설정 오류·포트 충돌이면 바로 죽는다. 잠깐 기다려 살아 있는지 본다.
sleep 3
if is_running; then
    echo "ifsmoverRest started (pid $(cat "$PID_FILE"))"
else
    echo "ifsmoverRest failed to start. see $BASE/log/console.log, $BASE/log/ifsmoverRest.log"
    rm -f "$PID_FILE"
    exit 1
fi

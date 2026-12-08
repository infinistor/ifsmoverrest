#!/bin/sh
# ifsmoverRest 를 멈춘다. start.sh 가 남긴 ifsmoverRest.pid 로 찾는다.
# 이 스크립트가 있는 디렉터리(설치 디렉터리)를 기준으로 동작한다. 어느 디렉터리에서 실행해도 된다.
#
# ifsmoverRest 만 멈춘다. ifsmoverRest 가 띄운 ifs_mover job 은 따로 돌고 있으므로 그대로 계속된다.

cd "$(dirname "$0")" || exit 1
BASE=$(pwd)
JAR="$BASE/lib/ifsmoverRest.jar"
PID_FILE="$BASE/ifsmoverRest.pid"
WAIT_SECONDS=30

if [ ! -f "$PID_FILE" ]; then
    echo "ifsmoverRest is not running (no $PID_FILE)"
    exit 0
fi

pid=$(cat "$PID_FILE")
# pid 가 다른 프로세스에 다시 쓰였으면 죽이지 않는다.
if [ -z "$pid" ] || [ ! -r "/proc/$pid/cmdline" ] || ! tr '\0' ' ' < "/proc/$pid/cmdline" | grep -qF "$JAR"; then
    echo "ifsmoverRest is not running (stale pid file, pid ${pid:-none})"
    rm -f "$PID_FILE"
    exit 0
fi

kill "$pid"
i=0
while [ -d "/proc/$pid" ] && [ $i -lt $WAIT_SECONDS ]; do
    sleep 1
    i=$((i + 1))
done

if [ -d "/proc/$pid" ]; then
    echo "ifsmoverRest (pid $pid) did not stop in ${WAIT_SECONDS}s, killing"
    kill -9 "$pid"
    sleep 1
fi

rm -f "$PID_FILE"
echo "ifsmoverRest stopped (pid $pid)"

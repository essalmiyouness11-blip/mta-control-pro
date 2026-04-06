#!/bin/bash
# [AGENT-GENERATED] Optimized JVM launch configuration for MTA Control Center
# Generated: 2026-04-06
# Usage: ./launch.sh [args...]

APP_DIR="$(cd "$(dirname "$0")" && pwd)"
LOG_DIR="$APP_DIR/logs"
mkdir -p "$LOG_DIR"

# Detect available memory and set heap accordingly
TOTAL_MEM_MB=$(free -m 2>/dev/null | awk '/^Mem:/{print $2}' || echo "4096")
if [ "$TOTAL_MEM_MB" -gt 8000 ]; then
    XMX="4g"
    XMS="1g"
elif [ "$TOTAL_MEM_MB" -gt 4000 ]; then
    XMX="2g"
    XMS="512m"
else
    XMX="1g"
    XMS="256m"
fi

JAVA_OPTS="\
  -Xms${XMS} \
  -Xmx${XMX} \
  -XX:+UseG1GC \
  -XX:MaxGCPauseMillis=200 \
  -XX:G1HeapRegionSize=16m \
  -XX:+HeapDumpOnOutOfMemoryError \
  -XX:HeapDumpPath=${LOG_DIR}/heapdump-$(date +%s).hprof \
  -Xlog:gc*:file=${LOG_DIR}/gc.log:time,uptime,level,tags:filecount=3,filesize=10m \
  --add-opens=javafx.graphics/com.sun.javafx.css=ALL-UNNAMED \
  --add-opens=javafx.base/com.sun.javafx.runtime=ALL-UNNAMED \
  --enable-native-access=javafx.graphics"

# Use shaded JAR if available, otherwise use maven target
if [ -f "$APP_DIR/lib/mta-control-center.jar" ]; then
    JAR="$APP_DIR/lib/mta-control-center.jar"
elif [ -f "$APP_DIR/target/mta-control-center-1.4.3-shaded.jar" ]; then
    JAR="$APP_DIR/target/mta-control-center-1.4.3-shaded.jar"
else
    echo "ERROR: No JAR file found. Run 'mvn package -DskipTests' first."
    exit 1
fi

echo "[LAUNCH] JVM: -Xms${XMS} -Xmx${XMX} G1GC HeapDump GCLog"
echo "[LAUNCH] JAR: $JAR"
exec java $JAVA_OPTS -jar "$JAR" "$@"

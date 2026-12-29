#!/bin/bash
# The logic tests, then the simulated phone: opens every screen, presses everything. Run build.sh first.
set -e
. "$(dirname "$0")/env.sh"
K="$KOTLIN/bin/kotlinc"; STD="$KOTLIN/lib/kotlin-stdlib.jar"; export JAVA_OPTS=-Xmx2g
logic() {
"$K" -nowarn app/src/main/java/app/edgewise/{Search,Tools,Phrases,Habits,Fit,Chance}.kt app/src/test/java/app/edgewise/*.kt -d build/tests.jar
java -cp "build/tests.jar:$STD" app.edgewise.SearchTestKt
}
# Neither half needs the other, so they run at the same time.
logic > build/logic.txt 2>&1 & LOGIC=$!
trap 'wait $LOGIC || { cat build/logic.txt; exit 1; }; cat build/logic.txt' EXIT
S=build/sim; rm -rf $S; mkdir -p $S/tool $S/o $S/fake $S/data
javac -nowarn -cp "$ANDROID_JAR" -d $S/o $(find simulate/src -name '*.java') 2>&1 | grep -A3 error && exit 1
javac -nowarn -cp "$JAVASSIST" -d $S/tool simulate/*.java
T="java -cp $S/tool:$JAVASSIST"
$T MakeFake "$ANDROID_JAR" $S/fake $S/o
$T Helpers $S/fake "$ANDROID_JAR" $S/o $S/o
$T Sm $S/fake $S/o
"$K" -nowarn -cp "$ANDROID_JAR:$S/o:build/cls" simulate/Drive.kt -d $S/drive.jar
timeout 300 java -Dsim.data=$S/data -XX:+UnlockDiagnosticVMOptions -XX:-BytecodeVerificationRemote -XX:-BytecodeVerificationLocal \
  -cp "$S/drive.jar:build/cls:$JSON:$S/fake:$S/o:$JAVASSIST:$STD:$ANDROID_JAR" app.edgewise.DriveKt > $S/out.txt 2>&1 || true
grep 'PROBLEM\|presses,' $S/out.txt | cut -c1-300
grep -q ', 0 different problems' $S/out.txt

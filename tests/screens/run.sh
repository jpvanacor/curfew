#!/bin/sh
# The real screens and the real watcher on a simulated phone (Robolectric: Android's own code, running on the JVM).
# These are the build's own ScreensTest, run here without the Android build tools: a stand-in takes the place of the
# app's generated resource numbers (tests/screens/stub).
# Needs a JDK (21 or later) and:
#   ANDROID_JAR  android.jar of the Android SDK (platforms/android-36/android.jar), to compile against
#   ROBO_LIBS    a folder with Robolectric and what it needs. Maven fills it:
#                  mvn -f tests/screens/pom.xml dependency:copy-dependencies -DoutputDirectory="$ROBO_LIBS"
# Optional:
#   ROBO_REPO    where Robolectric fetches its copy of Android on the first run (default: Maven Central)
set -e
cd "$(dirname "$0")/../.."
: "${ANDROID_JAR:?set ANDROID_JAR to the SDK's android.jar}"
: "${ROBO_LIBS:?set ROBO_LIBS to the folder Maven filled}"
OUT=${OUT:-$(mktemp -d)}
SRC=app/src/main/java/io/github/jpvanacor/curfew
mkdir -p "$OUT/main" "$OUT/tests" "$OUT/aar"
# The two AndroidX libraries come as .aar files: the classes are in a jar inside.
for a in "$ROBO_LIBS"/*.aar; do
    [ -e "$a" ] || continue
    n=$(basename "$a" .aar)
    [ -e "$OUT/aar/$n.jar" ] || { unzip -o -q "$a" classes.jar -d "$OUT/aar/$n" && mv "$OUT/aar/$n/classes.jar" "$OUT/aar/$n.jar"; }
done
LIBS=$(ls "$ROBO_LIBS"/*.jar "$OUT"/aar/*.jar | tr '\n' ':')
# 1. The app, with a stand-in for its resource numbers (tests/screens/stub).
javac -nowarn -Xlint:-options -proc:none -d "$OUT/main" -cp "$ANDROID_JAR" tests/screens/stub/io/github/jpvanacor/curfew/R.java $SRC/*.java
# 2. The tests.
javac -nowarn -Xlint:-options -proc:none -encoding UTF-8 -d "$OUT/tests" -cp "$OUT/main:$LIBS$ANDROID_JAR" app/src/test/java/io/github/jpvanacor/curfew/ScreensTest.java
# 3. Run them. Robolectric puts Android's own classes in place of the empty ones in android.jar.
java -Dfile.encoding=UTF-8 ${ROBO_REPO:+-Drobolectric.dependency.repo.url=$ROBO_REPO -Drobolectric.dependency.repo.id=mirror} \
    -cp "$OUT/tests:$OUT/main:$LIBS$ANDROID_JAR" org.junit.runner.JUnitCore io.github.jpvanacor.curfew.ScreensTest

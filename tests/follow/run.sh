#!/bin/sh
# Follow Orders and allowances, end to end, without a phone: the real Engine, Store, OrdersSync, OrdersLink, Allowance
# and Ticker against a fake phone.
# Needs a JDK (17 or later) and two files:
#   ANDROID_JAR  android.jar of the Android SDK (platforms/android-36/android.jar)
#   JSON_JAR     org.json (https://repo1.maven.org/maven2/org/json/json/20240303/json-20240303.jar),
#                because android.jar only holds empty stand-ins for it
set -e
cd "$(dirname "$0")/../.."
: "${ANDROID_JAR:?set ANDROID_JAR to the SDK's android.jar}"
: "${JSON_JAR:?set JSON_JAR to an org.json jar}"
OUT=${OUT:-$(mktemp -d)}
SRC=app/src/main/java/io/github/jpvanacor/curfew
mkdir -p "$OUT/gen/io/github/jpvanacor/curfew" "$OUT/main" "$OUT/sim"
cat > "$OUT/gen/io/github/jpvanacor/curfew/R.java" <<'R'
package io.github.jpvanacor.curfew;
public final class R {
    public static final class drawable { public static final int ic_stat_curfew = 1; }
    public static final class string { public static final int app_name = 2; }
    public static final class style { public static final int BlockTheme = 3; public static final int AppTheme = 4; }
}
R
# 1. Every source of the app compiles against the Android API.
javac -nowarn -Xlint:-options -proc:none -d "$OUT/main" -cp "$ANDROID_JAR" "$OUT/gen/io/github/jpvanacor/curfew/R.java" $SRC/*.java
# 2. The simulations and the fake phone. At run time the fakes come first, so they stand in for Android's classes.
javac -nowarn -Xlint:-options -proc:none -d "$OUT/sim" -cp "$OUT/main:$JSON_JAR:$ANDROID_JAR" $(find tests/follow/fake -name "*.java") tests/follow/FollowSim.java tests/follow/LimitSim.java
java -cp "$OUT/sim:$OUT/main:$JSON_JAR:$ANDROID_JAR" io.github.jpvanacor.curfew.FollowSim
java -cp "$OUT/sim:$OUT/main:$JSON_JAR:$ANDROID_JAR" io.github.jpvanacor.curfew.LimitSim

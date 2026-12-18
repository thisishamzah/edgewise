# Shared by the scripts. Every value can be set beforehand.
cd "$(dirname "${BASH_SOURCE[0]}")"
unset JAVA_TOOL_OPTIONS _JAVA_OPTIONS
VC=${VC:-18}; VN=${VN:-2.14}
FRAMEWORK=${FRAMEWORK:-/usr/lib/android-sdk/platforms/android-23/android.jar}
JAVASSIST=${JAVASSIST:-/usr/share/java/javassist.jar}
JSON=${JSON:-/usr/share/java/json-android.jar}
: "${KOTLIN:?Set KOTLIN to an unpacked Kotlin 1.8.22 compiler}"
ANDROID_JAR=${ANDROID_JAR:-$PWD/build/android-ext.jar}

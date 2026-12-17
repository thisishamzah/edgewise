#!/bin/bash
# Adds the newer Android methods that Edgewise uses to Ubuntu's Android 6 library. Only their names: the phone supplies the rest.
set -e
. "$(dirname "$0")/../env.sh"
W=build/stubs; rm -rf $W; mkdir -p $W/out $W/patched $W/tool
javac -nowarn -source 8 -target 8 -bootclasspath "$FRAMEWORK" -d $W/out $(find stubs/src -name '*.java') 2>&1 | grep -v 'warning' || true
javac -cp "$JAVASSIST" -d $W/tool stubs/Patch.java
java -cp "$JAVASSIST:$W/tool" Patch "$FRAMEWORK" $W/out $W/patched
cp "$FRAMEWORK" build/android-ext.jar
(cd $W/patched && zip -qr ../../android-ext.jar .); (cd $W/out && zip -qr ../../android-ext.jar .)

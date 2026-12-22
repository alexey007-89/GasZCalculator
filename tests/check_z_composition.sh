#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
source=core/src/main/kotlin/com/gazflow/gaszcalculator/ZCompositionInput.kt
core=core/src/main/kotlin/com/gazflow/gaszcalculator/GasCompressibility.kt
fixture=tests/ZCompositionInputTest.kt
if [ -n "${KOTLIN_LIB_DIR:-}" ]; then
    libraries=$(cd "$KOTLIN_LIB_DIR" && pwd)
    stdlib=$(find "$libraries" -maxdepth 1 -name 'kotlin-stdlib-*.jar' | head -n 1)
    "${JAVA:-java}" -cp "$libraries/*" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler \
        -no-stdlib -no-reflect -classpath "$stdlib" -d "$out" "$source" "$core" "$fixture"
    "${JAVA:-java}" -cp "$out:$stdlib" com.gazflow.gaszcalculator.ZCompositionInputTestKt
else
    "${KOTLINC:-kotlinc}" "$source" "$core" "$fixture" -include-runtime -d "$out/fixtures.jar"
    "${JAVA:-java}" -jar "$out/fixtures.jar"
fi

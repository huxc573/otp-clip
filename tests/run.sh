#!/usr/bin/env bash
# 提取规则单测：纯 JDK，不需要 Android SDK
set -euo pipefail
cd "$(dirname "$0")/.."
OUT="${OUT:-${TMPDIR:-/tmp}/otp-clip-test}"
rm -rf "$OUT" && mkdir -p "$OUT"
javac -encoding UTF-8 -d "$OUT" src/main/java/io/github/huxc573/otpclip/Otp.java tests/OtpTest.java
java -Dfile.encoding=UTF-8 -cp "$OUT" OtpTest

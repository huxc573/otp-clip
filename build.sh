#!/usr/bin/env bash
# 构建 验证码速取（OTP Clip）LSPosed 模块
# 纯 aapt2/javac/d8/apksigner，不依赖 Gradle。
# 版本号真源：仓库根 VERSION（一处）。versionCode 由版本号按公式推导，不手写。
# 用法：bash build.sh                      # 正式版，取 VERSION
#       VER_NAME=0.1.1-dev.2 bash build.sh # 预发布，只用来出测试包
# 产物：dist/OtpClip-<versionName>.apk
set -euo pipefail
cd "$(dirname "$0")"
ROOT=$(pwd)

SDK="${ANDROID_SDK:-${ANDROID_HOME:-$HOME/Android/Sdk}}"
BT="$SDK/build-tools/36.0.0"
AJ="$SDK/platforms/android-36/android.jar"
SRC="$ROOT/src/main"
LIBS="$ROOT/libs"
KEYDIR="${KEYDIR:-${HOME}/.otp-clip-signing}"
KSPROPS="$KEYDIR/otp-clip-signing.properties"
WORK="${WORK:-${TMPDIR:-/tmp}/otp-clip-build}"

API_JAR="$LIBS/api-102.jar"
SVC_JAR="$LIBS/service-102.jar"
IFACE_JAR="$LIBS/interface-102.jar"
ANN_AX_JAR="$LIBS/annotation-androidx.jar"
ANN_LIB_JAR="$LIBS/annotation-libxposed.jar"

# ---- 版本号：VERSION 一处写死，versionCode 推导（见 docs/VERSIONING.md）----
VER_NAME="${VER_NAME:-$(tr -d '[:space:]' < "$ROOT/VERSION")}"
BASE="${VER_NAME%%-*}"
PRE=""
if [ "$BASE" != "$VER_NAME" ]; then
  PRE="${VER_NAME#*-}"
fi
IFS='.' read -r V_MAJ V_MIN V_PAT <<<"$BASE"
for v in "$V_MAJ" "$V_MIN" "$V_PAT"; do
  case "$v" in '' | *[!0-9]*) echo "版本号格式不对: $VER_NAME（应为 MAJOR.MINOR.PATCH[-dev.N]）"; exit 1 ;; esac
done
if [ "$V_MIN" -gt 99 ] || [ "$V_PAT" -gt 99 ]; then
  echo "MINOR/PATCH 必须小于 100: $VER_NAME"
  exit 1
fi
VER_CODE=$(( V_MAJ * 10000 + V_MIN * 100 + V_PAT ))
if [ -n "$PRE" ]; then
  SUF="${PRE%%.*}"
  NUM="${PRE#*.}"
  if [ "$SUF" = "$PRE" ]; then
    echo "预发布要带序号: $VER_NAME（如 $BASE-dev.1）"
    exit 1
  fi
  case "$SUF" in
    dev | alpha | beta | rc) ;;
    *) echo "不支持的预发布后缀: $SUF（只认 dev / alpha / beta / rc）"; exit 1 ;;
  esac
  case "$NUM" in '' | *[!0-9]*) echo "预发布序号必须是数字: $PRE"; exit 1 ;; esac
  # 预发布与同号正式版同码：versionName 的后缀足以区分，装正式版不用先卸预发布
  VER_CODE=$VER_CODE
  # 预发布附构建元数据，便于追溯包对应哪次提交（SemVer §10，不参与优先级比较）
  SHA=$(git rev-parse --short HEAD 2>/dev/null || echo nogit)
  if ! git diff --quiet 2>/dev/null; then
    SHA="$SHA-dirty"
  fi
  VER_NAME="$VER_NAME+$SHA"
fi
echo "版本 $VER_NAME（versionCode $VER_CODE）"

MIN_SDK=21
TARGET_SDK=35

for f in "$BT/aapt2.exe" "$BT/d8.bat" "$BT/zipalign.exe" "$BT/apksigner.bat" \
         "$AJ" "$API_JAR" "$SVC_JAR" "$IFACE_JAR" "$KSPROPS"; do
  [ -f "$f" ] || { echo "缺少: $f"; exit 1; }
done

rm -rf "$WORK"
mkdir -p "$WORK/res" "$WORK/classes" "$WORK/dex" "$WORK/gen" "$ROOT/dist"

echo "[1/6] 编译资源"
"$BT/aapt2.exe" compile --dir "$SRC/res" -o "$WORK/res.zip"

echo "[2/6] 链接 APK"
"$BT/aapt2.exe" link \
  -o "$WORK/base.apk" \
  -I "$AJ" \
  --manifest "$SRC/AndroidManifest.xml" \
  --min-sdk-version "$MIN_SDK" \
  --target-sdk-version "$TARGET_SDK" \
  --version-code "$VER_CODE" \
  --version-name "$VER_NAME" \
  --java "$WORK/gen" \
  "$WORK/res.zip"

echo "[3/6] 编译 Java"
{
  find "$SRC/java" -name "*.java"
  find "$WORK/gen" -name "*.java"
} | while read -r f; do cygpath -w "$f"; done > "$WORK/sources.txt"

CP="$(cygpath -w "$AJ");$(cygpath -w "$API_JAR");$(cygpath -w "$SVC_JAR");$(cygpath -w "$IFACE_JAR");$(cygpath -w "$ANN_AX_JAR");$(cygpath -w "$ANN_LIB_JAR")"
javac -encoding UTF-8 -source 17 -target 17 -Xlint:-options \
  -cp "$CP" \
  -d "$WORK/classes" \
  @"$WORK/sources.txt"

echo "[4/6] 转 dex"
find "$WORK/classes" -name "*.class" | while read -r f; do cygpath -w "$f"; done > "$WORK/classes.txt"
"$BT/d8.bat" --min-api "$MIN_SDK" \
  --lib "$AJ" --lib "$API_JAR" --lib "$ANN_AX_JAR" --lib "$ANN_LIB_JAR" \
  --output "$WORK/dex" \
  @"$WORK/classes.txt" "$(cygpath -w "$SVC_JAR")" "$(cygpath -w "$IFACE_JAR")"

echo "[5/6] 打包 + 对齐"
cp "$WORK/base.apk" "$WORK/unaligned.apk"
D:/Dev/Python/Env/Python312/python.exe - "$WORK/unaligned.apk" "$WORK/dex/classes.dex" "$SRC/resources" <<'PY'
import os, sys, zipfile
apk, dex, resroot = sys.argv[1], sys.argv[2], sys.argv[3]
with zipfile.ZipFile(apk, "a", zipfile.ZIP_DEFLATED) as z:
    z.write(dex, "classes.dex")
    for base, _dirs, files in os.walk(resroot):
        for name in files:
            full = os.path.join(base, name)
            arc = os.path.relpath(full, resroot).replace(os.sep, "/")
            z.write(full, arc)
            print("  +", arc)
PY
"$BT/zipalign.exe" -f -p 4 "$WORK/unaligned.apk" "$WORK/aligned.apk"

echo "[6/6] 签名"
SP_STORE=$(sed -n 's/^storePassword=//p' "$KSPROPS" | tr -d '\r')
SP_ALIAS=$(sed -n 's/^keyAlias=//p' "$KSPROPS" | tr -d '\r')
SP_KEY=$(sed -n 's/^keyPassword=//p' "$KSPROPS" | tr -d '\r')
OUT="$ROOT/dist/OtpClip-${VER_NAME}.apk"
"$BT/apksigner.bat" sign \
  --ks "$KEYDIR/otp-clip-release.jks" \
  --ks-pass "pass:$SP_STORE" --key-pass "pass:${SP_KEY:-$SP_STORE}" --ks-key-alias "$SP_ALIAS" \
  --v4-signing-enabled false \
  --out "$OUT" "$WORK/aligned.apk"

"$BT/apksigner.bat" verify --print-certs "$OUT" | head -3
ls -l "$OUT"
echo "完成：$OUT"

#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
mkdir -p libs src/main/assets/asr src/main/res/raw
base=https://github.com/k2-fsa/sherpa-onnx/releases/download
model=sherpa-onnx-streaming-zipformer-small-ctc-zh-int8-2025-04-01
fetch() {
  curl --proto '=https' --proto-redir '=https' -fL --retry 3 "$base/$1" -o "$tmp/$2"
  echo "$3  $tmp/$2" | sha256sum -c -
}
fetch v2.0.4/sherpa-onnx-static-link-onnxruntime-2.0.4.aar sherpa.aar 0a8a733aeec4da28f0a22375606ee1c7d8b9c7125babd707a9a0d4e3a3975087
fetch "asr-models/$model.tar.bz2" model.tar.bz2 b3b309f7ce4a737195fcc6963ea19b0653a7d3401580af5ae0d3e284cbb71f0b
tar -xjf "$tmp/model.tar.bz2" -C "$tmp" "./$model/model.int8.onnx" "./$model/tokens.txt"
install -m 644 "$tmp/sherpa.aar" libs/sherpa-onnx-2.0.4.aar
install -m 644 "$tmp/$model"/{model.int8.onnx,tokens.txt} src/main/assets/asr/
# Build-only certificate. Replace with the host certificate before LAN pairing.
if [[ ! -f src/main/res/raw/host.pem ]]; then
  openssl req -new -x509 -newkey ec -pkeyopt ec_paramgen_curve:prime256v1 -nodes \
    -keyout "$tmp/key.pem" -out src/main/res/raw/host.pem -days 365 \
    -subj /CN=AgentHub-example -addext 'subjectAltName=IP:192.0.2.10'
fi

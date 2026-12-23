# AgentHub 服务端部署与换机手册

适用于本项目的 Linux 单机部署。命令按 Ubuntu 24.04、Bash、同一普通用户编写。以下操作均在**新机器**执行，只有备份、切流和回退步骤涉及旧机器。不要在正在工作的旧目录直接运行替换命令。

## 1. 先选迁移方式

| 目标 | 做法 | 手机操作 |
|---|---|---|
| 换一台电脑，先跑通局域网（推荐） | 完成第 2～5 节，第 6 节依次执行 A、B | 新 IP 或证书需要重新构建并配对 |
| 只换公网隧道的回源电脑，公网域名不变 | 第 2～5 节和第 7 节，新旧回源不要同时接同一个隧道 | 只用原内置公网地址时可按第 6 节 B 重新配对，局域网入口仍指向旧机 |
| 保留原机，手机同时管理另一台 | 给新机独立的系统可信 HTTPS 入口，按第 6 节 C 添加 | 原配对保持不变 |
| 只迁服务端，沿用 Android 构建机 | 新机部署 host，原构建机只同步改过的地址和新公钥证书 | 在原构建机用原签名打包，配对用新机生成的密钥 |

**权限边界**　手机发起的普通 Codex 任务默认可用宿主账号的文件、命令、网络和 MCP。已有明确限制的会话、排查提示词及业务决策另行处理。选择可信的非 root 用户，限制 39437 只允许手机所在的可信网络访问。公网只通过受认证的 HTTPS 入口。不要将密钥、会话数据、私有工作流和 Android 签名文件放入源码包。

### 本机实况与依赖

| 组件 | 当前值及作用 |
|---|---|
| 服务 | 用户级 systemd 单元 agenthub.service，工作目录 ~/Android/AgentHub，入口 host/server.cjs |
| 局域网 | 手机 → HTTPS 192.0.2.10:39437，POST 根路径，内置证书及设备 Bearer 密钥 |
| 公网 | 手机 → https://agent.example.invalid/codex → NATAPP → 本机 Nginx 127.0.0.1:9443 → HTTPS 39437 |
| 网关 | Nginx 还监听回环 HTTP 9000。网关使用独立 Basic 凭据，后端核验请求签名和时间。流式响应为 NDJSON |
| Codex | CLI 0.179.0、app-server 0.180.0。宿主通过 ~/.codex/app-server-control/app-server-control.sock 连接 |
| Pi | 1.3.0，负责 Pi 会话、调度意图识别、工作流提炼等。仅安装 Codex 不能完整使用调度 |
| 运行环境 | Node.js 22.23.3、ws 8.22.0、Python 3、OpenSSL、Git、grep、gio。Android SDK 只在构建手机端时需要 |

这些版本是当前机器的实测组合。先按此组合复现，升级前单独验证 Codex 的 RPC 和 Pi 的流式事件。

## 2. 准备程序和运行账号

先在目标机准备 Node.js 22.23.3 和 npm、Codex CLI、Pi CLI。使用团队认可的安装来源，核对版本。当前 Pi 对应 npm 包为 @earendil-works/pi-coding-agent@1.3.0，要求 Node.js 至少为 22.19.0。使用下列命令克隆公开仓库。已有同名目录时先移走或备份。

```bash
sudo apt-get update
sudo apt-get install -y ca-certificates openssl python3 git grep libglib2.0-bin
mkdir -p "$HOME/Android"
git clone https://github.com/clearcodecn/AgentHub.git "$HOME/Android/AgentHub"
cd "$HOME/Android/AgentHub"
node -v
npm -v
# 若尚未安装 CLI 且使用用户级 npm，可按下列版本安装
# npm install -g @openai/codex@0.179.0 @earendil-works/pi-coding-agent@1.3.0
codex --version
pi --version
command -v node pi codex
npm install --prefix "$PWD" --no-save --no-package-lock ws@8.22.0
node -p "require.resolve('ws')"
```

最后一行应指向新项目的 node_modules。旧机器恰好从 ~/node_modules 加载 ws，直接复制 host 容易漏掉它。已有源码可跳过克隆。服务端单独部署至少保留整个 host 目录，含 nginx 和 rename-session。

### 同一账号启动 Codex，并验证 Pi

```bash
codex login status || codex login
codex app-server daemon start
codex app-server daemon version
test -S "$HOME/.codex/app-server-control/app-server-control.sock" && echo 'Codex socket OK'
pi --list-models
```

Codex 版本输出应显示 running。首次运行 Pi 时用 `pi` 进入交互界面，按当前模型提供商配置登录和默认模型。可用 `pi --no-tools --no-session --no-extensions --no-mcp --no-skills -p '仅回复 OK'` 做小额模型调用测试。只列出模型不能证明账号可用。

AgentHub 不负责启动 Codex。当前机器的 daemon 后端为 pid。需要无人值守时，在确认支持该命令后运行 `codex app-server daemon bootstrap`，重启机器后复查 socket 和版本。如果由其他服务管理 Codex，沿用原有管理方式，避免启动第二份。

## 3. 新机地址、证书和设备密钥

以下示例用 `192.168.1.50`。**改成手机可以访问的新机物理网卡 IPv4**，建议使用固定地址或 DHCP 地址保留。不要填写 127.0.0.1、穿透域名或示例 IP。后续命令在同一个 Bash 终端执行。

```bash
cd "$HOME/Android/AgentHub"
ip -br -4 addr
export LAN_IP=192.168.1.50
export CONF="$HOME/.config/agenthub"
ip -o -4 addr show | awk '{print $4}' | cut -d/ -f1 | grep -Fx "$LAN_IP"
```

上一条必须输出选定地址。然后在新拷贝中替换旧 IP。服务端独立部署若没有 src 目录，跳过手机源码替换，之后在构建机执行该行。

```bash
sed -i "s/192\\.0\\.2\\.10/$LAN_IP/g" host/server.cjs host/check.py host/agenthub.service host/nginx/agenthub.conf
if test -d src; then
  sed -i "s/192\\.0\\.2\\.10/$LAN_IP/g" src/main/java/local/agenthub/Servers.java
fi
grep 'server.listen' host/server.cjs
```

新机器首次使用下面的初始化块。遇到已有文件会停止，不会覆盖旧密钥。若要沿用同一 IP 和证书，必须安全转移配套私钥，并确保旧机已退出该地址。通常建议新机生成独立证书和密钥。

```bash
(
  set -euC
  umask 077
  install -d -m 700 "$CONF"
  for f in token key.pem cert.pem gateway; do
    test ! -e "$CONF/$f" || { echo "已存在 $f，停止初始化"; exit 1; }
  done
  openssl rand -hex 32 > "$CONF/token"
  openssl req -x509 -newkey ec -pkeyopt ec_paramgen_curve:prime256v1 -nodes \
    -keyout "$CONF/key.pem" -out "$CONF/cert.pem" -days 365 -sha256 \
    -subj '/CN=AgentHub' -addext "subjectAltName=IP:$LAN_IP,IP:127.0.0.1,DNS:AgentHub"
  chmod 600 "$CONF"/{token,key.pem,cert.pem}
  openssl x509 -in "$CONF/cert.pem" -noout -dates -ext subjectAltName
)
```

证书里的 IP 用于局域网校验，AgentHub 名称用于 Nginx 上游校验。到期前轮换证书要同时更新 Nginx 信任文件和 App 内置证书。手机只需要公钥证书，绝不能复制 key.pem 到手机。

## 4. 启动服务

原服务使用本机 7898 端口的 HTTP 代理。下列命令默认移除该代理行。新机确有相同代理时保留该行，或按实际地址修改。不要依赖交互式 shell 的别名，systemd 不会自动加载 nvm、pyenv 和 .zshrc。

```bash
cd "$HOME/Android/AgentHub"
install -d -m 700 "$HOME/.config/systemd/user" "$HOME/.agents/workflow"
cp -rn host/rename-session "$HOME/.agents/workflow/"
UNIT="$HOME/.config/systemd/user/agenthub.service"
install -m 600 host/agenthub.service "$UNIT"
NODE_BIN=$(type -P node)
PI_BIN=$(type -P pi)
test -x "$NODE_BIN" && test -x "$PI_BIN" && sed -i \
  -e "s|^ExecStart=.*|ExecStart=$NODE_BIN host/server.cjs|" \
  -e "s|^Environment=PATH=.*|Environment=PATH=$(dirname "$NODE_BIN"):$(dirname "$PI_BIN"):%h/.local/bin:/usr/local/bin:/usr/bin:/bin|" \
  -e '/^Environment=HTTPS_PROXY=/d' "$UNIT"
systemd-analyze --user verify "$UNIT"
sudo loginctl enable-linger "$USER"
systemctl --user daemon-reload
systemctl --user enable --now agenthub.service
systemctl --user status agenthub.service --no-pager
loginctl show-user "$USER" -p Linger
ss -lnt | grep ':39437'
```

如果 Node 或 Pi 路径包含空格，手工编辑单元并核实 PATH 和 ExecStart。Pi 的凭据若仅存在于 shell 环境，可在单元的 [Service] 中指定权限为 600 的 EnvironmentFile，单独配置必要变量。不要把凭据写入源码。重新部署已在运行的单元时，确认没有在途 Pi 任务或未处理原生审批，执行 `systemctl --user daemon-reload` 和 `systemctl --user restart agenthub`。重启会断开当前流，且可能中断 Pi 子进程。

## 5. 先验收局域网

```bash
cd "$HOME/Android/AgentHub"
node host/test.cjs
node --test host/*.test.cjs
python3 - <<'PY'
import sys
sys.path.insert(0,'host')
from check import call
ping = call(op='ping')
print(ping)
assert ping == {'service':'AgentHub','ready':True}
result = call(op='list')
assert not result.get('error'), result.get('error')
print('会话数', len(result['rows']))
PY
curl --noproxy '*' --cacert "$CONF/cert.pem" -sS -o /dev/null -w '%{http_code}\n' \
  -X POST "https://$LAN_IP:39437/" -d '{"op":"ping"}'
```

等待几秒再检查 ready。签名或设备密钥缺失的直连请求应返回 403。新机器没有会话时列表可以为空。等 Codex 和 Pi 都至少有一个有消息的会话后，再运行 `python3 host/check.py`，该脚本会读取两种引擎的首条会话。默认测试会跳过需要 LIVE 环境变量的模型测试。

## 6. 手机接入

### A. 新 IP 或新局域网证书，重新构建

在构建机准备 JDK 17、Gradle 8.13、Android SDK Platform 36、Build Tools 和 platform-tools。项目使用 AGP 8.11.1，支持 Android 13 及以上的 arm64 设备。首次构建先下载语音依赖。优先在原构建机使用原 debug 签名，避免覆盖安装时报签名不一致。

```bash
cd "$HOME/Android/AgentHub"
sudo apt-get install -y curl bzip2
./prepare-android.sh
# 构建机和宿主不同时，用已核对的新机公钥证书替换以下来源
install -m 644 "$CONF/cert.pem" src/main/res/raw/host.pem
grep 'String LAN=' src/main/java/local/agenthub/Servers.java
# 首次联网构建，下载 Gradle 依赖。安卓工具路径按实际位置填写
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64
export ANDROID_HOME="$HOME/Android/Sdk"
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$HOME/Android/gradle-8.13/bin:$PATH"
gradle testDebugUnitTest lintDebug assembleDebug
adb devices -l
adb -d install -r build/outputs/apk/debug/AgentHub-debug.apk
```

如果还要公网访问，先完成第 7 节的域名替换和 gateway 生成，再统一构建、配对。只在局域网使用时不用创建 gateway，首次配对的设备不要选择公网入口。源码包内的 env.sh.example 是原机器路径示例，按实际路径调整后保存到 ../env.sh。项目的 ./install.sh 会加载它、离线构建、USB 安装并配对，首次构建无缓存时不要直接运行。

### B. 内置入口配对，已安装兼容版本时不用再装

在持有新机密钥的可信电脑上执行。以下使用单台 USB 设备。无线调试时先 `adb connect 手机IP:端口`，核对型号后将整个命令块中的 `adb -d` 换成 `adb -s 手机IP:端口`。不要向不确定的设备写入凭据。

```bash
(
  set -eu
  adb -d shell am force-stop local.agenthub
  adb -d shell run-as local.agenthub mkdir -p files
  adb -d shell -T run-as local.agenthub sh -c "'umask 077; cat > files/token'" < "$CONF/token"
  if test -f "$CONF/gateway"; then
    adb -d shell -T run-as local.agenthub sh -c "'umask 077; cat > files/gateway'" < "$CONF/gateway"
  fi
  adb -d shell am start -W -n local.agenthub/.MainActivity
)
```

这套配对流程依赖可用 run-as 的 debug 包。配对前保存手机草稿。App 中打开「… → 服务端」，选择局域网或内网穿透并切换，核对会话列表。两个内置入口共用一份 token，配对新机后不能靠内置入口同时管理两台不同宿主。清除 App 数据会移除配对、设置和本地编号。

### C. 另加服务端，保留原机

打开「… → 服务端 → ＋ 添加服务端」，填写名称、完整 HTTPS 地址和新机 token 文件中的 64 位十六进制密钥。自定义地址使用系统信任的 HTTPS 证书及请求签名，不使用内置局域网证书，也不会自动发送内置公网 Basic 凭据。因此不能直接填本手册的自签 IP 地址或要求 Basic 的 /codex。没有兼容入口时优先选 A，不要通过关闭现有网关认证解决。

## 7. 可选公网入口

只在局域网使用时跳过本节。当前 NATAPP 公网端终止 TLS，隧道服务商可以接触转发内容。敏感信息优先使用可信内网。配置公网前确保新域名归你控制，旧域名失效时及时停用手机上相关入口。不要把隧道直接指向 39437。

### 选择回源端口

- **回环 HTTP 9000**　隧道客户端与 Nginx 同机，公网仍为 HTTPS。新机没有本地 TLS 证书时用这个方案。下面的命令只生成回环配置，不开放外部 HTTP。
- **回环 HTTPS 9443**　现机使用此方案。保留模板的两个 9443 监听和 ssl 配置，替换证书路径，设置隧道客户端匹配回源证书的主机名和信任链。模板里的 old.example.invalid 是旧回源证书名称，不会随公网域名自动变化。不能完成回源证书验证时不要关闭验证。

先生成网关凭据并准备独立配置。默认新机没有同名 Nginx 文件。若已有服务复用 9000，请先备份配置，只合并 /codex 的 location 与上游证书设置，避免覆盖其他路由。检查脚本假定 9000 使用本配置作为默认虚拟主机。

```bash
cd "$HOME/Android/AgentHub"
sudo apt-get install -y nginx
sudo install -d /etc/nginx/agenthub-routes
bash host/nginx/setup-auth.sh
sudo install -m 644 "$CONF/cert.pem" /etc/nginx/agenthub.pem
# 替换为实际公网主机名，只填域名
export PUBLIC_HOST=agent.example.com
sed -e "s|^    server_name .*|    server_name $PUBLIC_HOST;|" \
    -e '/:9443 ssl;/d' -e '/^    ssl_/d' \
    host/nginx/agenthub.conf > "$CONF/agenthub.conf"
grep -E 'listen|server_name|proxy_pass|proxy_ssl_verify' "$CONF/agenthub.conf"
```

使用 9443 时，生成配置的 sed 命令去掉中间两个删除表达式，再编辑 `$CONF/agenthub.conf` 中证书和私钥路径。两种模式都要检查 proxy_pass 是否为新机 IP，保留 proxy_ssl_verify、proxy_ssl_name、Basic 认证、清除上游 Authorization 以及关闭缓冲。自定义其他路由放在 /etc/nginx/agenthub-routes/ 下的 .conf 文件。

```bash
sudo install -m 644 "$CONF/agenthub.conf" /etc/nginx/conf.d/agenthub.conf
sudo nginx -t && sudo systemctl reload nginx
python3 host/check_tunnel.py --local
```

使用你的隧道账号配置 HTTPS 域名，将回源指向同机 127.0.0.1 的 9000 或 9443，保留 /codex 路径、POST 请求体和认证头。原机用户单元名是 natapp.service，隧道程序、账号、证书和服务单元不在包中。新机需按自己的供应商配置开机启动。旧机和新机不要用同一凭据抢占隧道。

如果公网域名变化，构建手机端前同步替换下面三个文件。旧手机曾选用旧公网地址时，升级后在「服务端」手动选择新的内网穿透入口。若只迁移 host，分别在对应源码目录执行。线上地址必须用 HTTPS，不要用重定向修正路径。

```bash
sed -i "s|https://agent.example.invalid/codex|https://$PUBLIC_HOST/codex|g" host/check_tunnel.py
if test -d src; then
  sed -i "s|https://agent.example.invalid/codex|https://$PUBLIC_HOST/codex|g" \
    src/main/java/local/agenthub/Servers.java src/test/java/local/agenthub/ChatTest.java
fi
python3 host/check_tunnel.py
```

本地和公网脚本都应输出 `gateway, signature, ping and replay checks OK`，并收到首行和约 5 秒后的心跳。公网未认证返回 401，仅有 Basic、签名错误或重放返回 403。出现 502 先检查上游监听、证书和 Nginx 错误日志。检查通过后按第 6 节配对，手机关掉 Wi-Fi，切换「内网穿透」验证一次。

## 8. 迁移业务环境和历史会话

**程序、账号和历史分开迁移。** 空白新机能 ping 通不代表能操作原来的仓库或工单。若只需全新环境，跳过历史还原，重新登录并创建测试会话。

| 来源 | 处理方式 |
|---|---|
| ~/Android/AgentHub | 复制源码包，排除 build、.gradle 和本机缓存。Android 语音依赖通过 prepare-android.sh 获取 |
| ~/.agents/workflow/ | 按需复制每个工作流目录与 WORKFLOW.md，检查里面的内部路径、默认联系人和发布目标 |
| ~/.agents/skills/、~/.codex/skills/ | 审核后同步所需技能及脚本，检查权限、依赖和符号链接。插件及其登录另行恢复 |
| ~/.codex/config.toml | 按需合并 MCP、项目路径等配置。不要整份覆盖新机账号配置。检查绝对路径、程序版本和环境变量 |
| ~/.codex/sessions/、archived_sessions/、索引和 state_*.sqlite | 需要旧对话时做同版本、停写的一致性备份。还原到独立用户目录验证，不能只搬 JSONL 就假定列表会完整恢复 |
| ~/.pi/agent/sessions/ | 按需恢复 JSONL。会话里的 cwd 必须在新机存在，Pi 的模型、扩展、mcp.json 和账号需单独配置 |
| ~/.config/agenthub/dispatch.json、queries.json | 只在原会话 ID 一并保留时恢复。前者包含调度记录，后者记录排查、调度和权限类型。已删除会话的记录需要核对 |
| decision-cache.json、turn-grants.json | 新机不复制。前者可重建，后者是执行中轮次的授权，不能当永久授权迁移 |
| token、gateway、key.pem、cert.pem | 默认新机重建并重新配对。备份时单独加密保管，禁止提交到 Git |
| 代码库、worktrees、Git/SSH、MCP 及开发工具 | 单独恢复，尽量保持相同目录。核对每个仓库的 origin、分支、未提交修改和 git worktree list。关联工作树的 .git 可能仍指向旧机 |
| Android 签名 | 原构建机的 ~/.android/debug.keystore 决定能否覆盖安装。需在新机构建时单独安全转移，不能随源码分发 |

### 旧机备份与切流顺序

1. 记录正在执行、待审批和已提交的外部任务。等关键任务结束，暂停手机发送，停旧机 AgentHub 和其他写入会话的客户端。如要做 Codex 冷备，在所有任务都已结束后停止 daemon。不要复制正在写入的 SQLite 主文件或运行时 socket。
2. 做受保护的用户目录快照。包含会话、索引、配套数据库文件和工作树。只向可信机器传输。不要把旧账号令牌、代理密码或整个主目录混入程序压缩包。
3. 目标机首次启动前完成历史还原，已经启动则先停写。不要直接合并两套有数据的 SQLite。先用隔离目录演练，核对历史条数、会话 ID、项目路径和工作流。会话编号和置顶等手机偏好另存于手机，清除 App 数据后可能重新编号。
4. 新机先验收局域网，再切隧道、配对手机。检查至少一条历史会话和一条无副作用的测试消息。不要用真实发布、合并或通知验证连接。
5. 回退时停止新机 AgentHub 和新隧道，恢复旧机 daemon、AgentHub 和旧回源。若已更换 APK 内置证书、地址或密钥，用原签名安装旧包并恢复旧配对。核对外部任务状态后再续发，避免重复部署。

### MCP 和 Skills 自检

可按需接入项目管理、日志查询、数据库和浏览器等 MCP 服务。它们都在 AgentHub 之外。迁移后按需要恢复，不能只拷贝服务目录。

- 检查每个工具的启动命令、工作目录、解释器和凭据来源，确保 daemon 的用户可以访问。
- 在新机本地检查 `codex mcp list`，不要把含凭据的输出发到群聊。再在会话中使用各系统的只读查询验证，注册成功不能代替实际调用。若更新配置后未加载，在无活动任务时重启 Codex daemon，并再次检查 AgentHub ready。

## 9. 常见故障

| 现象 | 优先排查 |
|---|---|
| 启动后反复重启 | `journalctl --user -u agenthub -n 80 --no-pager`。检查 Node 路径、ws、证书、64 位小写十六进制 token 和 IP 是否存在 |
| ready 为 false | 核对 daemon 和 AgentHub 是否同一 Linux 用户，检查 socket、Codex 登录及版本 |
| 手机连接失败 | 先跑第 5 节。检查手机到新 IP 的路由和防火墙，证书 SAN、APK 中 host.pem、手机 token 及当前所选服务端 |
| 公网 401 或 403 | 检查 gateway 与 htpasswd 是否配套，App 是否使用内置公网地址、设备密钥和系统校时。请求时间允许偏差约 120 秒 |
| 流式输出卡住 | 分别跑 --local 和公网探针，检查代理缓冲、压缩、读取超时、路径改写和隧道 |
| 直聊正常但调度失败 | 核对服务单元 PATH、Pi 版本、账号及代理。旧机的 127.0.0.1:7898 不一定适用新机 |
| 手机提示需要 USB 配对 | 按第 6 节 B 写入凭据。ADB 已连接不代表 App 已配对 |
| INSTALL_FAILED_UPDATE_INCOMPATIBLE | 新旧签名不一致。优先用原签名重建，不要先卸载导致本地数据丢失 |
| 旧会话找不到或不能执行 | 检查 Codex 索引、Pi 会话路径、项目 cwd 和用户权限。普通 Codex 和 Orca 各取最近 80 个未归档会话。Orca 在「会话 → 筛选 → Orca」显示，不触发全局语音提醒 |

**交付验收**　确认重启后服务可用、手机能切换服务端、未认证请求被拒绝、流式响应正常、历史项目可定位、工作流可见、需要的 MCP 只读查询成功。最后再恢复日常任务。

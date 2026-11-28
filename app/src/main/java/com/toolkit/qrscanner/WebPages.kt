package com.toolkit.qrscanner

/**
 * 生成电脑浏览器访问的网页（纯字符串拼接，无外部依赖）。
 * 上传使用原生二进制 POST，服务端按 Content-Length 流式落盘。
 */
object WebPages {

    private fun esc(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&#39;")

    private fun url(s: String): String = java.net.URLEncoder.encode(s, "UTF-8")

    private fun sizeText(size: Long): String = when {
        size < 1024 -> "$size B"
        size < 1024 * 1024 -> "%.1f KB".format(size / 1024.0)
        size < 1024L * 1024 * 1024 -> "%.1f MB".format(size / (1024.0 * 1024.0))
        else -> "%.2f GB".format(size / (1024.0 * 1024.0 * 1024.0))
    }

    private fun shell(title: String, body: String, active: String = ""): String {
        fun nav(href: String, label: String, key: String): String {
            val cls = if (active == key) " class=\"on\"" else ""
            return "<a href=\"$href\"$cls>$label</a>"
        }

        return """
        <!DOCTYPE html>
        <html lang="zh-CN">
        <head>
        <meta charset="UTF-8">
        <meta name="viewport" content="width=device-width, initial-scale=1">
        <title>$title</title>
        <style>
          * { box-sizing: border-box; }
          body { margin:0; font-family:-apple-system,"Microsoft YaHei",sans-serif; background:#f5f6f8; color:#222; }
          header { background:#2f7d5b; color:#fff; padding:13px 20px; display:flex; align-items:center; gap:20px; flex-wrap:wrap; }
          header b { font-size:17px; }
          header nav { display:flex; gap:6px; }
          header a { color:#fff; text-decoration:none; font-size:14px; padding:6px 12px; border-radius:7px; }
          header a:hover, header a.on { background:rgba(255,255,255,.2); }
          main { max-width:900px; margin:20px auto; padding:0 16px 32px; }
          .card { background:#fff; border-radius:12px; padding:18px; margin-bottom:16px; box-shadow:0 1px 3px rgba(0,0,0,.07); }
          h2 { margin:0 0 12px; font-size:16px; }
          .sub { color:#888; font-size:13px; line-height:1.6; margin:-4px 0 12px; }
          .hero { display:flex; align-items:center; gap:14px; margin:8px 0 22px; }
          .heroIcon { width:46px; height:46px; border-radius:12px; background:#e8f3ed; display:flex; align-items:center; justify-content:center; flex:none; }
          .heroTitle { font-size:20px; font-weight:bold; }
          .heroSub { color:#888; font-size:13px; margin-top:3px; }
          .grid { display:grid; grid-template-columns:repeat(auto-fit,minmax(230px,1fr)); gap:14px; }
          .tile { background:#fff; border-radius:14px; padding:20px; text-decoration:none; color:inherit; box-shadow:0 1px 3px rgba(0,0,0,.07); border:1px solid #eee; transition:transform .15s; }
          .tile:hover { transform:translateY(-2px); }
          .tileIcon { width:42px; height:42px; border-radius:11px; display:flex; align-items:center; justify-content:center; margin-bottom:14px; }
          .tile.blue .tileIcon { background:#e8f0fe; }
          .tile.teal .tileIcon { background:#e5f4f1; }
          .tileTitle { font-size:17px; font-weight:bold; margin-bottom:6px; }
          .tile.blue .tileTitle { color:#1a60b8; }
          .tile.teal .tileTitle { color:#1a8069; }
          .tileDesc { color:#777; font-size:13px; line-height:1.6; min-height:42px; }
          .tileGo { display:inline-block; margin-top:14px; background:#f2f4f6; border-radius:8px; padding:7px 13px; font-size:13px; color:#333; }
          input[type=file], textarea {
            width:100%; padding:10px; border:1px solid #d5d8dd; border-radius:8px; font-size:14px;
          }
          textarea { min-height:130px; resize:vertical; line-height:1.5; }
          textarea[readonly] { background:#f8f9fa; }
          button {
            margin-top:12px; background:#2f7d5b; color:#fff; border:0; border-radius:8px;
            padding:10px 20px; font-size:14px; cursor:pointer;
          }
          button:hover { background:#276a4c; }
          button.ghost { background:#eef1f3; color:#333; }
          button.ghost:hover { background:#e2e6e9; }
          table { width:100%; border-collapse:collapse; font-size:14px; }
          th, td { text-align:left; padding:9px 8px; border-bottom:1px solid #eee; }
          th { color:#666; font-weight:600; }
          td.op a { color:#1976D2; text-decoration:none; margin-right:12px; }
          td.op a.del { color:#c62828; }
          .empty { color:#999; padding:22px 0; text-align:center; }
          .tip { color:#888; font-size:13px; line-height:1.7; }
          .msg { background:#fff8e1; color:#8a6d00; padding:10px 14px; border-radius:8px; margin-bottom:14px; font-size:14px; }
          .status { color:#999; font-size:12px; margin-top:6px; }
          .clipBanner { display:block; background:#e5f4f1; border:1px solid #bfe0d5; border-radius:12px; padding:14px 16px; margin-bottom:18px; text-decoration:none; color:#1a5c4a; }
          .clipBanner b { font-size:14px; }
          .clipBanner p { margin:5px 0 0; font-size:13px; line-height:1.5; color:#2c6b59; word-break:break-all; }
          .clipBanner span { float:right; font-size:12px; }
          #progress { display:none; height:6px; background:#e8e8e8; border-radius:3px; margin-top:12px; overflow:hidden; }
          #progress > i { display:block; height:100%; width:0; background:#2f7d5b; transition:width .2s; }
        </style>
        </head>
        <body>
        <header>
          <b>工具箱互传</b>
          <nav>
            ${nav("/", "首页", "home")}
            ${nav("/files", "文件", "files")}
            ${nav("/clipboard", "剪贴板", "clipboard")}
          </nav>
        </header>
        <main>$body</main>
        </body>
        </html>
    """.trimIndent()
    }

    /** 打开 IP 看到的第一页：功能大卡片，不用记任何路径 */
    fun homePage(phoneText: String): String {
        val banner = if (phoneText.isEmpty()) {
            """<a id="clipBanner" class="clipBanner" href="/clipboard" style="display:none;"><b>手机发来的文字</b><span>查看并复制 →</span><p id="clipBannerText"></p></a>"""
        } else {
            """<a id="clipBanner" class="clipBanner" href="/clipboard"><b>手机发来的文字</b><span>查看并复制 →</span><p id="clipBannerText">${esc(phoneText)}</p></a>"""
        }

        val script = """
            <script>
            function checkPhoneClip() {
              var xhr = new XMLHttpRequest();
              xhr.open('GET', '/clipboard/live?t=' + Date.now(), true);
              xhr.onload = function () {
                if (xhr.status !== 200) return;
                var v = xhr.responseText;
                var b = document.getElementById('clipBanner');
                if (!b) return;
                b.style.display = v ? 'block' : 'none';
                if (v) {
                  document.getElementById('clipBannerText').textContent = v.length > 120 ? v.substring(0, 120) + '…' : v;
                }
              };
              xhr.send();
            }
            setInterval(checkPhoneClip, 2000);
            checkPhoneClip();
            </script>
        """.trimIndent()

        return shell(
            "工具箱互传",
            """
        $banner
        <div class="hero">
          <div class="heroIcon">
            <svg width="24" height="24" viewBox="0 0 24 24" fill="none" stroke="#2f7d5b" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><rect x="3" y="4" width="18" height="14" rx="2"/><path d="M8 21h8M12 18v3M8 9h3M8 12h6"/></svg>
          </div>
          <div>
            <div class="heroTitle">工具箱互传</div>
            <div class="heroSub">选择一个功能开始，不需要输入任何路径</div>
          </div>
        </div>
        <div class="grid">
          <a class="tile blue" href="/files">
            <div class="tileIcon">
              <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="#1a60b8" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8z"/><path d="M14 2v6h6"/><path d="M12 18v-6M9 15l3-3 3 3"/></svg>
            </div>
            <div class="tileTitle">文件互传</div>
            <div class="tileDesc">上传文件到手机「下载」文件夹，或下载手机里的文件</div>
            <div class="tileGo">进入 →</div>
          </a>
          <a class="tile teal" href="/clipboard">
            <div class="tileIcon">
              <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="#1a8069" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><rect x="8" y="2" width="8" height="4" rx="1"/><path d="M16 4h2a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2h2"/><path d="M9 12h6M9 16h4"/></svg>
            </div>
            <div class="tileTitle">剪贴板</div>
            <div class="tileDesc">电脑和手机互相发送文字，打开页面就自动显示</div>
            <div class="tileGo">进入 →</div>
          </a>
        </div>
        <p class="tip" style="margin-top:22px;">电脑和手机需连接同一个 WiFi。关闭手机 App 后服务自动停止，这个页面也就打不开了。</p>
        $script
        """,
            "home"
        )
    }

    fun indexPage(files: List<FileShareManager.SharedFile>, folderReady: Boolean, msg: String? = null): String {
        val notice = if (msg.isNullOrBlank()) "" else """<div class="msg">${esc(msg)}</div>"""

        val uploadCard = if (folderReady) {
            """
            <div class="card">
              <h2>上传到手机「下载」文件夹</h2>
              <p class="sub">文件会直接出现在手机的「下载」里，不会建子文件夹。</p>
              <input type="file" id="fileInput">
              <button type="button" onclick="uploadFile()">上传</button>
              <div id="progress"><i id="progressBar"></i></div>
            </div>
            """.trimIndent()
        } else {
            """
            <div class="card">
              <h2>尚未设置共享文件夹</h2>
              <p class="tip">请在手机上打开「文件互传」页面，点击“选择 Download 文件夹”授权一次。</p>
            </div>
            """.trimIndent()
        }

        val listCard = if (files.isEmpty()) {
            """
            <div class="card">
              <h2>手机「下载」文件夹</h2>
              <div class="empty">暂无文件</div>
            </div>
            """.trimIndent()
        } else {
            val rows = StringBuilder()
            for (f in files) {
                if (f.isDirectory) continue
                rows.append(
                    """
                    <tr>
                      <td>${esc(f.name)}</td>
                      <td>${sizeText(f.size)}</td>
                      <td class="op">
                        <a href="/download?name=${url(f.name)}">下载</a>
                        <a class="del" href="/delete?name=${url(f.name)}" onclick="return confirm('确定删除 ${esc(f.name)} 吗？')">删除</a>
                      </td>
                    </tr>
                    """.trimIndent()
                )
            }
            """
            <div class="card">
              <h2>手机「下载」文件夹</h2>
              <table>
                <tr><th>文件名</th><th>大小</th><th>操作</th></tr>
                $rows
              </table>
            </div>
            """.trimIndent()
        }

        val script = """
            <script>
            function uploadFile() {
              var input = document.getElementById('fileInput');
              var file = input.files[0];
              if (!file) { alert('请先选择文件'); return; }
              var bar = document.getElementById('progress');
              var inner = document.getElementById('progressBar');
              bar.style.display = 'block';
              inner.style.width = '0%';
              var xhr = new XMLHttpRequest();
              xhr.open('POST', '/upload?name=' + encodeURIComponent(file.name), true);
              xhr.setRequestHeader('Content-Type', 'application/octet-stream');
              xhr.upload.onprogress = function (e) {
                if (e.lengthComputable) inner.style.width = (e.loaded / e.total * 100) + '%';
              };
              xhr.onload = function () { location.reload(); };
              xhr.onerror = function () { alert('上传失败'); bar.style.display = 'none'; };
              xhr.send(file);
            }
            </script>
        """.trimIndent()

        return shell(
            "文件互传",
            notice + uploadCard + listCard + script +
                """<p class="tip">提示：上传中断不会留下垃圾文件，下次开启服务会自动清理。</p>""",
            "files"
        )
    }

    /** fromPc: 电脑发给手机的文字；fromPhone: 手机发给电脑的文字 */
    fun clipboardPage(fromPc: String, fromPhone: String, msg: String? = null): String {
        val notice = if (msg.isNullOrBlank()) "" else """<div class="msg">${esc(msg)}</div>"""

        val script = """
            <script>
            function sendText() {
              var text = document.getElementById('clipText').value;
              if (!text) { alert('请先输入文字'); return; }
              var xhr = new XMLHttpRequest();
              xhr.open('POST', '/clipboard', true);
              xhr.setRequestHeader('Content-Type', 'text/plain; charset=utf-8');
              xhr.onload = function () { location.reload(); };
              xhr.onerror = function () { alert('发送失败'); };
              xhr.send(new TextEncoder().encode(text));
            }
            function copyToPc() {
              var el = document.getElementById('phoneText');
              var v = el.value;
              if (!v) { alert('手机还没有发送内容'); return; }
              function done() { document.getElementById('pcCopyStatus').textContent = '已复制到电脑剪贴板'; }
              function fallback() {
                el.focus(); el.select();
                try { document.execCommand('copy'); done(); }
                catch (e) { alert('浏览器不允许自动复制，请手动按 Ctrl+C'); }
              }
              if (navigator.clipboard && window.isSecureContext) {
                navigator.clipboard.writeText(v).then(done).catch(fallback);
              } else { fallback(); }
            }
            function refreshPhone() {
              var xhr = new XMLHttpRequest();
              xhr.open('GET', '/clipboard/live?t=' + Date.now(), true);
              xhr.onload = function () {
                if (xhr.status !== 200) return;
                var v = xhr.responseText;
                var el = document.getElementById('phoneText');
                if (el.value !== v) { el.value = v; document.getElementById('pcCopyStatus').textContent = ''; }
                document.getElementById('phoneStatus').textContent = v ? '已收到手机发送的内容' : '等待手机发送…';
              };
              xhr.send();
            }
            setInterval(refreshPhone, 2000);
            refreshPhone();
            </script>
        """.trimIndent()

        return shell(
            "剪贴板",
            """
            $notice
            <div class="card">
              <h2>手机 → 电脑</h2>
              <p class="sub">在手机 App 的「剪贴板」页面点「读取手机剪贴板」或手动输入文字，再点「发送到电脑」。这里会自动出现。</p>
              <textarea id="phoneText" readonly placeholder="等待手机发送…">${esc(fromPhone)}</textarea>
              <div id="phoneStatus" class="status">${if (fromPhone.isEmpty()) "等待手机发送…" else "已收到手机发送的内容"}</div>
              <button type="button" onclick="copyToPc()">复制到电脑剪贴板</button>
              <span id="pcCopyStatus" class="status" style="margin-left:10px;"></span>
            </div>
            <div class="card">
              <h2>电脑 → 手机</h2>
              <p class="sub">在这里粘贴文字，点发送后回到手机 App 的「剪贴板」页面复制使用。</p>
              <textarea id="clipText" placeholder="在这里粘贴文字…">${esc(fromPc)}</textarea>
              <button type="button" onclick="sendText()">发送到手机</button>
            </div>
            $script
            <p class="tip">内容只保存在手机内存里，关闭 App 后自动清空。网页每 2 秒自动刷新，不用手动刷新。</p>
            """.trimIndent(),
            "clipboard"
        )
    }
}

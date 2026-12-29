"""使用独立浏览器上下文和模拟响应验证前端，不调用实际业务接口。"""

import os
import socket
import subprocess
import time
import urllib.request
from pathlib import Path
from urllib.parse import urlsplit

from playwright.sync_api import expect, sync_playwright

ROOT = Path(__file__).resolve().parents[1]


def ok(r, d):
    r.fulfill(json={"code": 200, "data": d, "message": "ok"})


def doc(id):
    return dict(
        id=id,
        category="review",
        status=0,
        title="doc" + str(id),
        content="sample",
        creatorManaged=True,
    )


def handle(r, base, route_api):
    url = r.request.url
    path = urlsplit(url).path
    if not url.startswith(base + "/"):
        return r.abort()
    if not path.startswith("/api/"):
        return r.continue_()
    if path == "/api/user/profile":
        return ok(r, dict(userId=1, username="admin", role="ADMIN"))
    if path.startswith("/api/user/favorites"):
        return ok(r, [])
    return route_api(r, path)


def check_creator(page, base):
    # 挂起首次保存与旧路由请求，验证迟到响应不会清空用户的新输入。
    reviews = []
    saves = []
    pending = []
    late = []

    def route_api(r, path):
        if path.startswith("/api/creator/articles"):
            if r.request.method in ["POST", "PUT"]:
                saves.append((r.request.method, r.request.post_data_json["content"]))
                if len(saves) == 1:
                    return pending.append(r)
                return ok(
                    r,
                    dict(
                        id=15, status=2 if r.request.post_data_json.get("submit") else 0
                    ),
                )
            if path == "/api/creator/articles":
                return ok(r, dict(records=[], total=0))
            id = int(path.split("/")[-1])
            if id == 16:
                return late.append(r)
            return ok(r, doc(id))
        if path == "/api/admin/articles/1":
            return ok(r, dict(doc(1), status=2, authorId=2, submissionVersion=7))
        if path == "/api/admin/articles/1/review":
            reviews.append(r.request.post_data_json)
            return r.fulfill(status=409, json={"code": 409, "message": "稿件已重新送审"})
        if path == "/api/admin/articles":
            rows = [
                dict(doc(i), status=st, creatorManaged=m)
                for i, (st, m) in enumerate(
                    [(2, True), (3, True), (0, True), (1, True), (0, False)], 1
                )
            ]
            return ok(r, dict(records=rows, total=5))
        return ok(r, dict(records=[], total=0))

    page.route("**/*", lambda r: handle(r, base, route_api))
    page.goto(base + "/creator/editor", wait_until="domcontentloaded")
    title = page.locator(".title-input input")
    content = page.locator(".content-textarea textarea").first
    title.fill("draft")
    content.fill("one")
    page.get_by_text("保存草稿", exact=True).click()
    for _ in range(40):
        if pending:
            break
        page.wait_for_timeout(50)
    assert pending
    content.fill("two")
    ok(pending[0], dict(id=15, status=0))
    expect(page.get_by_text("已保存提交时的草稿，后续修改尚未保存")).to_be_visible()
    expect(content).to_have_value("two")
    page.get_by_text("保存草稿", exact=True).click()
    page.wait_for_url("**/creator/editor/15")
    assert saves == [("POST", "one"), ("PUT", "two")], saves
    expect(content).to_have_value("two")
    content.fill("three")

    def move(id):
        page.evaluate(
            "id=>{import('/src/router/index.js').then(m=>m.default.push('/creator/editor/'+id))}",
            id,
        )

    move(16)
    page.get_by_text("留在本页", exact=True).click()
    expect(page.get_by_text("留在本页", exact=True)).to_have_count(0)
    expect(content).to_have_value("three")
    move(16)
    page.get_by_text("放弃修改并离开", exact=True).click()
    page.wait_for_url("**/creator/editor/16")
    for _ in range(40):
        if late:
            break
        page.wait_for_timeout(50)
    assert late
    move(17)
    expect(title).to_have_value("doc17")
    with page.expect_response("**/api/creator/articles/16") as delayed:
        ok(late[0], doc(16))
    delayed.value.finished()
    expect(title).to_have_value("doc17")
    print(
        "draft save, subsequent update, route cancellation and out-of-order loads passed"
    )
    page.set_viewport_size({"width": 390, "height": 844})
    content.fill("mobile draft")
    page.get_by_role("button", name="提交审核", exact=True).click()
    expect(content).to_be_disabled()
    page.get_by_role("button", name="再检查一下", exact=True).click()
    expect(page.get_by_text("再检查一下", exact=True)).to_have_count(0)
    expect(content).to_be_enabled()
    expect(content).to_have_value("mobile draft")
    page.get_by_role("button", name="提交审核", exact=True).click()
    page.get_by_role("button", name="确认提交", exact=True).click()
    page.wait_for_url(base + "/creator")
    assert saves[-1] == ("PUT", "mobile draft")
    print("mobile confirm, cancel and submit passed")
    page.set_viewport_size({"width": 1450, "height": 945})
    page.goto(base + "/admin/articles", wait_until="domcontentloaded")
    rows = page.locator("tr.el-table__row")
    expect(rows).to_have_count(5)
    for n in [0, 1, 2]:
        expect(rows.nth(n).locator("input[type=checkbox]")).to_be_disabled()
        expect(rows.nth(n).get_by_text("上架", exact=True)).to_have_count(0)
        expect(rows.nth(n).get_by_text("编辑", exact=True)).to_have_count(0)
    expect(rows.nth(3).get_by_text("下架", exact=True)).to_be_visible()
    expect(rows.nth(4).get_by_text("上架", exact=True)).to_be_visible()
    rows.nth(3).locator(".el-checkbox").first.click()
    expect(page.get_by_text("批量发布", exact=True)).to_be_disabled()
    rows.nth(0).get_by_text("去审校", exact=True).click()
    expect(page.get_by_role("tab", name="测评投稿")).to_have_attribute(
        "aria-selected", "true"
    )
    page.get_by_role("button", name="审阅处理").first.click()
    page.get_by_role("button", name="通过并发布").click()
    expect(page.get_by_text("稿件已重新送审")).to_be_visible()
    expect(page.get_by_role("dialog")).to_have_count(0)
    assert reviews == [dict(approved=True, reason="", submissionVersion=7)]
    print("admin controls and stale review passed")


def check_device(page, base):
    # 管理端必须保留读取时的版本。遇到冲突后不能丢失当前输入或自动重试。
    changes = []
    phone = dict(id=51, name="Test Phone", slug="test-phone", category="phones",
                 brand="Apple", rootBrand="Apple", released="2026-01", editVersion=4,
                 summary="sample", specs={"屏幕": "6 英寸"}, skus=[])

    def route_api(r, path):
        if path == "/api/devices/page":
            return ok(r, dict(records=[phone], total=1))
        if path == "/api/admin/brands":
            return ok(r, dict(records=[dict(name="Apple", rootName="Apple")], total=1))
        if path == "/api/admin/devices/51":
            if r.request.method == "PUT":
                changes.append(r.request.post_data_json)
                return r.fulfill(status=409, json={"code": 409, "message": "设备已更新"})
            return ok(r, phone)
        return ok(r, dict(records=[], total=0))

    page.route("**/*", lambda r: handle(r, base, route_api))
    page.goto(base + "/admin/devices", wait_until="domcontentloaded")
    page.get_by_role("button", name="编辑", exact=True).first.click()
    name = page.locator("#device-name")
    expect(name).to_have_value("Test Phone")
    name.fill("Edited Phone")
    page.get_by_role("button", name="保存", exact=True).click()
    expect(page.get_by_text("设备已更新")).to_be_visible()
    expect(name).to_have_value("Edited Phone")
    assert len(changes) == 1 and changes[0]["editVersion"] == 4
    print("stale device edit passed")


def check_home_interaction(page, base):
    # 故意挂起全站榜和品牌树，验证其他区域先渲染，迟到的数据不覆盖键盘选择。
    waiting = {}
    scripts = []
    page.on("request", lambda req: scripts.append(req.url) if req.resource_type == "script" else None)
    page.emulate_media(reduced_motion="reduce")

    def phones(prefix):
        return [dict(id=n, name=f"{prefix} {n}", slug=f"phone-{n}", category="phones",
                     price="暂无报价" if n == 1 else "¥5999 起", brand="测试",
                     image="data:image/png;base64,AA==") for n in range(1, 5)]

    def route_api(r, path):
        if path == "/api/devices/hot":
            if "category=" in r.request.url:
                return ok(r, phones("分类"))
            waiting["hot"] = r
            return
        if path == "/api/brands/tree":
            waiting["brands"] = r
            return
        if path == "/api/devices/page":
            return ok(r, dict(records=phones("最新"), total=4))
        if path.endswith("/page"):
            return ok(r, dict(records=[], total=0))
        return ok(r, [])

    page.route("**/*", lambda r: handle(r, base, route_api))
    page.goto(base + "/home_backup", wait_until="domcontentloaded")
    title = page.locator(".hero-title")
    expect(title).to_have_text("最新 1")
    expect(page.locator(".stage-fallback")).to_have_text("最新 1")
    expect(page.locator(".ruler-cell").first).to_be_visible()
    expect(page.locator(".skeleton-device")).to_have_count(0)
    expect(page.locator(".skeleton-hot-lead")).to_be_visible()
    expect(page.locator(".dock-progress, .hero-lab-webgl")).to_have_count(0)
    expect(page.locator(".billboard-price")).to_have_text("暂无报价")
    assert page.locator(".billboard-price").evaluate("el => getComputedStyle(el).letterSpacing") in ("normal", "0px")
    dock = page.locator(".dock-tab")
    dock.first.focus()
    page.keyboard.press("ArrowLeft")
    expect(dock.last).to_be_focused()
    expect(title).to_have_text("最新 4")
    page.keyboard.press("Home")
    page.keyboard.press("ArrowRight")
    expect(page.locator(".billboard-price")).to_have_text("¥5999 起")
    expect(dock.nth(1)).to_be_focused()
    expect(page.locator(".stage-fallback")).to_have_text("最新 2")
    expect(page.locator(".billboard [role=status]")).to_contain_text("最新 2")
    tabs = page.locator(".hot-tab")
    tabs.first.focus()
    page.keyboard.press("ArrowRight")
    expect(tabs.nth(1)).to_be_focused()
    expect(page.locator(".hot-lead-title")).to_have_text("分类 1")
    ok(waiting["hot"], phones("热门"))
    ok(waiting["brands"], [dict(id=n, name=f"品牌{n}", logo="data:image/png;base64,AA==") for n in range(10)])
    expect(page.locator(".brand-card")).to_have_count(10)
    expect(title).to_have_text("最新 2")
    expect(page.locator(".hot-lead-title")).to_have_text("分类 1")
    page.keyboard.press("Home")
    expect(page.locator(".hot-lead-title")).to_have_text("热门 1")
    assert not any("three.js" in url or "gsap" in url or "heroLabThree" in url for url in scripts)
    print("home partial loading, keyboard selection, failed image, reduced motion and price spacing passed")


def check_home_entry(page, base):
    # 两个已撤销的入口不再映射首页。减弱动效只关闭正式首页漫游，保留新版功能矩阵。
    held_models = []

    def serve_home(r):
        if r.request.url == base + "/models/home/sony-wh-1000xm6.glb":
            held_models.append(r)
            return
        handle(r, base, lambda req, path:
               ok(req, dict(records=[], total=0) if path.endswith("/page") else []))

    page.route("**/*", serve_home)
    page.emulate_media(reduced_motion="reduce")
    for path in ("/home_test1", "/home_test2"):
        page.goto(base + path, wait_until="domcontentloaded")
        expect(page.locator(".not-found-code")).to_contain_text("ERR_404_NOT_FOUND")
        expect(page).to_have_url(base + path)
    for path in ("/home_backup", "/"):
        page.goto(base + path, wait_until="domcontentloaded")
        expect(page.locator(".billboard")).to_be_visible()
        expect(page).to_have_url(base + path)
        expect(page.locator(".app-header.is-lab-home [data-nav-path='/']")).to_have_attribute("aria-current", "page")
        expect(page.locator("#home-features")).to_have_count(int(path != "/home_backup"))
        expect(page.locator(".journey-seamless")).to_have_count(0)

    if page.evaluate("!!document.createElement('canvas').getContext('webgl2')"):
        page.emulate_media(reduced_motion="no-preference")
        expect(page.locator(".journey-seamless.is-drawer-cover")).to_be_visible()
        down = page.locator(".journey-seamless .down")
        expect(down).to_be_visible(timeout=30000)
        expect(page.locator("html.is-journey-playing")).to_have_count(0)
        page.wait_for_timeout(400)
        assert page.evaluate("scrollY") == 0
        # 页首的滑块不能被横跨舞台的透明顶栏拦截。
        bar = page.locator(".journey-scrollbar")
        expect(bar).to_be_visible()
        assert bar.evaluate("""el => {
            const rect = el.getBoundingClientRect()
            return document.documentElement.clientWidth === innerWidth &&
              document.elementFromPoint(rect.right - 7, rect.top + 12) === el
        }""")
        # 点击「向下滚动」是启动播放的手势之一。
        down.click()
        expect(page.locator("html.is-journey-playing")).to_have_count(1, timeout=30000)
        page.wait_for_function("scrollY > 30")
        expect(bar).to_be_hidden()
        # 播放入口已验证；慢速 CI 中不再等待第二次滚轮事件，直接用跳过按钮接管动画。
        page.locator(".journey-seamless .skip").dispatch_event("click")
        portal = page.locator(".corridor-portal")
        expect(portal.get_by_role("heading", name="按品类探索")).to_be_focused()
        expect(bar).to_be_visible()
        expect(portal.get_by_role("link", name="全部机型")).to_be_in_viewport()
        expect(page.locator('.journey-seamless nav [aria-current="step"]')).to_have_attribute(
            "aria-label", "按品类探索")
        expect(page).to_have_url(base + "/")
        expect(page.locator(".journey-seamless .loading")).to_have_count(1)
        expect(page.locator(".journey-seamless .cinema > canvas")).to_have_css("opacity", "0")
        assert held_models
        held_models.pop().continue_()
        expect(page.locator(".journey-seamless .loading")).to_have_count(0, timeout=30000)
        portal.get_by_role("link", name="全部机型").click()
        expect(page).to_have_url(base + "/devices", timeout=30000)
        expect(bar).to_have_count(0)
        # 重新打开首页：不应自动播放，向下的鼠标滚轮才启动。
        page.goto(base + "/", wait_until="domcontentloaded")
        expect(page.locator(".journey-seamless .down")).to_be_visible(timeout=30000)
        expect(page.locator("html.is-journey-playing")).to_have_count(0)
        page.mouse.wheel(0, 120)
        expect(page.locator("html.is-journey-playing")).to_have_count(1, timeout=30000)
        page.wait_for_function("scrollY > 30")
        # 游戏壳的两轮提示各用完四个键，鼠标和键盘都能完成一轮。
        page.locator(".journey-seamless nav button").nth(1).click()
        entry = page.locator(".game-entry")
        entry.click(timeout=30000)
        game = page.locator(".case-game[open]")
        screen = game.locator("output")
        for use_keyboard in (False, True):
            prompts = []
            for _ in range(4):
                key = screen.inner_text()
                prompts.append(key)
                if use_keyboard:
                    page.keyboard.press(key.lower())
                else:
                    game.get_by_role("button", name=key, exact=True).click()
            assert sorted(prompts) == list("ABXY")
        expect(screen).to_have_text("8/8")
        game.locator(".retry").click()
        page.keyboard.press("b" if screen.inner_text() == "A" else "a")
        expect(game.locator(".miss")).to_have_count(1)
        page.keyboard.press("Escape")
        expect(game).to_have_count(0)
        expect(entry).to_be_visible()
    print("guest homepage, backup, removed routes, reduced motion and playback checks passed")


def check_home_journey(page, base):
    # 真实加载本地 GLB，接口仍走模拟数据。跳过动画时不能影响原有榜单和焦点。
    shader_errors = []
    page.on("console", lambda msg: shader_errors.append(msg.text)
            if ("WebGLProgram" in msg.text and msg.type == "error") or
            "GL_INVALID_" in msg.text or "FRAMEBUFFER_INCOMPLETE" in msg.text else None)
    page.emulate_media(reduced_motion="no-preference")
    page.route("**/*", lambda r: handle(r, base, lambda req, path:
               ok(req, dict(records=[], total=0) if path.endswith("/page") else [])))
    page.goto(base + "/home_test", wait_until="domcontentloaded")
    expect(page.locator('.app-header.is-lab-home [data-nav-path="/"]')).to_have_attribute("aria-current", "page")
    expect(page.locator('.billboard')).to_have_count(1)
    expect(page).to_have_url(base + "/home_test")
    if not page.evaluate("!!document.createElement('canvas').getContext('webgl2')"):
        expect(page.locator('.journey')).to_have_count(0)
        expect(page.locator('.billboard')).to_be_visible()
        print("WebGL2 unavailable, checked homepage fallback only")
        return

    play = page.locator('.cinema .play')
    expect(play).to_be_enabled(timeout=15000)
    play.click()
    page.wait_for_function("scrollY > 30")
    # 播放时 3D 漫游每帧滚动，CI 的软件 WebGL 下 Playwright 的鼠标点击会因按钮持续动画/导航等待而超时。
    # 第一下已经验证真实点击可启动，这里直接触发同一按钮的 click 事件验证暂停，避免把测试驱动器的稳定性检查误判为功能失败。
    play.dispatch_event("click")
    expect(play).to_have_attribute("aria-label", "播放漫游")
    rail = page.locator('.cinema nav button')
    expect(rail).to_have_count(7)
    # 章节包含跨段快进和逆向定位。进度指示与模型绘制必须同时就绪。
    for i, mark in [(1, 19), (2, 35), (3, 51), (4, 70), (5, 86), (6, 99), (0, 0)]:
        rail.nth(i).click()
        page.wait_for_function("""t => {
          const panel = document.querySelector('.cinema')
          return panel && !panel.querySelector('.loading') &&
            Math.abs(parseFloat(panel.style.getPropertyValue('--progress')) - t) < .08
        }""", arg=mark, timeout=60000)
        expect(rail.nth(i)).to_have_attribute("aria-current", "step")
        if i == 6:
            expect(page.locator('.explore a')).to_have_count(2)
    # 章节停留点不经过合成峰值，另测光圈、扫光和落笔后反向拖回的状态。
    titles = {2: '数码硬件图鉴', 19: '小米 17 Pro Max', 35: 'MatePad Pro Max', 51: 'iPad Pro',
              70: 'AirPods Pro 3', 74: 'FreeBuds Pro 5', 77.6: 'FreeClip 2', 86: 'WH-1000XM6',
              99: '探索数码世界'}
    for mark in [2, 5.5, 15, 19, 25, 30, 35, 40.7, 44.5, 45, 45.5, 49, 51, 60, 62.8, 63.8,
                 64.5, 65, 65.6, 67, 70, 72.2, 74, 76, 77.6, 79.4, 80.6, 81, 81.5, 82.6, 84.5,
                 86, 88.7, 91, 93, 95, 97.7, 99, 97.2, 94, 86, 81.5, 80.6, 77.6, 76, 74,
                 72.2, 67, 65, 63.8, 45, 30, 15, 2]:
        page.evaluate("""t => {
          const track = document.querySelector('.journey')
          const panel = track.querySelector('.cinema')
          const top = scrollY + track.getBoundingClientRect().top - parseFloat(getComputedStyle(panel).top)
          window.scrollTo({top: top + (track.offsetHeight - panel.offsetHeight) * t / 100, behavior: 'instant'})
        }""", mark)
        page.wait_for_function("""t => {
          const panel = document.querySelector('.cinema')
          return panel && !panel.querySelector('.loading') &&
            Math.abs(parseFloat(panel.style.getPropertyValue('--progress')) - t) < .03
        }""", arg=mark, timeout=60000)
        if mark in titles:
            expect(page.locator('.cinema h2')).to_have_text(titles[mark])
        if mark >= 93:
            # 收尾文字淡入前及反向回拖后，隐藏的入口不能获得焦点。
            expect(page.locator('.finale .copy[inert]')).to_have_count(int(mark < 97.5))
        if mark in (45, 51):
            # 深色键盘进入时仍需要浅色播放控件，镜头后撤再切换到浅色背景样式。
            expect(page.locator('.cinema.daylight')).to_have_count(int(mark == 51))
        if mark in (64.5, 65, 65.6):
            expect(page.locator('.cinema')).to_have_css('--field', '1')
        if mark == 65:
            # 声场中段不绘制设备，调整窗口后检查进度保持和后续帧缓冲恢复。
            size = page.viewport_size
            for viewport in [dict(size, height=size['height'] + 80), size]:
                page.set_viewport_size(viewport)
                current = page.evaluate("""async () => {
                    for (let i = 0; i < 5; i++) await new Promise(requestAnimationFrame)
                    return parseFloat(document.querySelector('.cinema').style.getPropertyValue('--progress'))
                }""")
                assert abs(current - mark) < .05, current
        if mark in (63.8, 67):
            opacity = page.locator('.cinema').evaluate("e => parseFloat(e.style.getPropertyValue('--field'))")
            assert 0 < opacity < 1
    # 切换单场景深度采样与双场景合成后，检查 WebGL 是否报告纹理或帧缓冲错误。
    assert page.locator('.cinema canvas').evaluate("c => c.getContext('webgl2').getError()") == 0
    assert not shader_errors, shader_errors
    page.locator('.cinema .skip').click()
    expect(page.locator('.billboard')).to_be_focused()
    expect(page.locator('.billboard')).to_be_in_viewport()
    # 从旧漫游切回正式首页时应卸载旧场景，挂载新版漫游，后退仍能恢复。
    page.locator('.app-header [data-nav-path="/"]').click()
    expect(page).to_have_url(base + "/")
    expect(page.locator('.journey, .home-page .enter')).to_have_count(0)
    expect(page.locator('.journey-seamless.is-drawer-cover')).to_be_visible()
    expect(page.locator('#home-features')).to_have_count(1)
    page.go_back()
    expect(page).to_have_url(base + "/home_test")
    expect(page.locator('.cinema .play')).to_be_enabled(timeout=15000)
    page.emulate_media(reduced_motion="reduce")
    expect(page.locator('.journey')).to_have_count(0)
    print("home journey playback, seven chapters, reverse seek and skip passed")


def check_home_motion(page, base):
    # 模拟不支持 WebGL2 的浏览器，确认窄屏不下载动画，切至桌面只尝试一次初始化。
    page.set_viewport_size({"width": 390, "height": 844})
    page.add_init_script("""{
      const getContext = HTMLCanvasElement.prototype.getContext
      window.webglAttempts = 0
      HTMLCanvasElement.prototype.getContext = function (type, ...args) {
        if (type === 'webgl2') { window.webglAttempts++; return null }
        return getContext.call(this, type, ...args)
      }
    }""")
    scripts = []
    page.on("request", lambda req: scripts.append(req.url) if req.resource_type == "script" else None)

    def route_api(r, path):
        if path == "/api/devices/hot":
            return ok(r, [dict(id=n, name=f"设备 {n}", slug=f"phone-{n}", category="phones",
                               brand="测试") for n in range(1, 5)])
        if path == "/api/brands/tree":
            return ok(r, [dict(id=n, name=f"品牌{n}", logo="data:image/png;base64,AA==") for n in range(20)])
        if path.endswith("/page"):
            return ok(r, dict(records=[], total=0))
        return ok(r, [])

    page.route("**/*", lambda r: handle(r, base, route_api))
    page.goto(base + "/home_backup", wait_until="domcontentloaded")
    expect(page.locator(".hero-title")).to_have_text("设备 1")
    expect(page.locator(".dock-progress")).to_be_visible()
    expect(page.locator(".home-page .enter, .journey")).to_have_count(0)
    assert not any("three.js" in url or "gsap" in url or "heroLabThree" in url for url in scripts)
    delayed = []
    page.route("**/home/heroLabThree.js*", lambda r: delayed.append(r))
    with page.expect_request("**/home/heroLabThree.js*"):
        page.set_viewport_size({"width": 1450, "height": 945})
    # 动态导入尚未完成时切到减少动态效果，迟到的模块不应再创建画布。
    page.emulate_media(reduced_motion="reduce")
    expect(page.locator(".dock-progress")).to_have_count(0)
    delayed[0].continue_()
    page.evaluate("async () => { await import('/src/components/home/heroLabThree.js') }")
    assert page.evaluate("window.webglAttempts") == 0
    page.emulate_media(reduced_motion="no-preference")
    page.wait_for_function("window.webglAttempts === 1")
    assert not any("DeviceJourney.vue" in url or "/home/journey" in url for url in scripts)
    expect(page.locator(".hero-lab-grid-fallback")).to_be_visible()
    expect(page.locator(".hero-lab-webgl")).to_have_count(0)
    page.locator(".dock-tab").first.focus()
    expect(page.locator(".dock-progress")).to_have_css("animation-play-state", "paused")
    page.keyboard.press("End")
    expect(page.locator(".hero-title")).to_have_text("设备 4")
    page.emulate_media(reduced_motion="reduce")
    expect(page.locator(".dock-progress")).to_have_count(0)
    page.emulate_media(reduced_motion="no-preference")
    expect(page.locator(".dock-progress")).to_have_count(1)
    assert page.evaluate("window.webglAttempts") == 1
    page.get_by_role("button", name="暂停轮播").click()
    page.get_by_role("button", name="继续轮播").click()
    expect(page.locator(".dock-progress")).to_have_css("animation-play-state", "running")
    page.locator(".marquee-toggle").focus()
    page.keyboard.press("Tab")
    page.keyboard.press("Tab")
    expect(page.locator(".marquee-group:not([aria-hidden]) .brand-card").first).to_be_focused()
    expect(page.locator(".marquee-group[aria-hidden]").first).to_be_hidden()
    expect(page.locator(".dock-progress")).to_have_css("animation-play-state", "paused")
    print("mobile lazy loading, WebGL fallback, motion changes, focus and offscreen pause passed")


def check_hot(page, base):
    # 全站榜冷启动，切到品类后仅第一台有真实热度。
    def route_api(r, path):
        if path == "/api/devices/hot":
            filtered = "category=" in r.request.url
            return ok(r, [dict(id=n, name=f"Phone {n}", slug=f"phone-{n}",
                               category="phones", brand="Apple", released="2026-01",
                               realHeat=filtered and n == 1) for n in range(1, 9)])
        if path.endswith("/page"):
            return ok(r, dict(records=[], total=0))
        return ok(r, [])

    page.route("**/*", lambda r: handle(r, base, route_api))
    page.goto(base + "/home_backup", wait_until="domcontentloaded")
    expect(page.locator("#home-hot")).to_have_text("近期发布")
    expect(page.locator(".rank-pill")).to_have_text("近期发布")
    expect(page.locator(".sub-rank-num").first).to_have_text("近期")
    page.set_viewport_size({"width": 390, "height": 844})
    page.locator(".hot-tab").nth(1).click()
    expect(page.locator("#home-hot")).to_have_text("热门与近期发布")
    expect(page.locator(".rank-pill")).to_have_text("NO.01")
    expect(page.locator(".sub-rank-num")).to_have_text(["近期"] * 6)
    # 同型号多个存储版本对应不同电量时，不给整台设备统一冠以最高容量。
    assert page.evaluate("""async () => {
        const { evaluateBestForSpecRow } = await import('/src/utils/compare/compareBestMetric.js')
        const compare = value => evaluateBestForSpecRow('电池容量',
          [{ id: 1, value }, { id: 2, value: '7000mAh' }])
        return compare('7150mAh（16GB+1TB） / 6850mAh（其他版本）') === null
          && compare('7150mAh').winners.has(1)
    }""")
    print("home heat source, category fallback and multi-version capacity passed")


def check_ai(page, base):
    cfg = dict(
        activeProvider="openai",
        configVersion=4,
        openaiModel="cloud",
        openaiBaseUrl="https://example.test",
        ollamaBaseUrl="http://localhost:11434",
        ollamaModel="local",
        openaiConfigured=True,
        ragDocumentCount=7,
    )
    pending = []
    gets = []
    writes = []

    def route_api(r, path):
        if path == "/api/admin/ai/rag/rebuild":
            assert not r.request.post_data or r.request.post_data == "null"
            return pending.append(r)
        if path == "/api/admin/ai/config":
            if r.request.method != "GET":
                writes.append(r.request.post_data_json["configVersion"])
                cfg.update(configVersion=5, openaiBaseUrl="https://new.example.test")
                return r.fulfill(status=409, json={"code": 409, "message": "配置已更新"})
            gets.append(1)
            if len(gets) == 3:
                return r.fulfill(
                    status=503, json={"code": 503, "message": "test failure"}
                )
            return ok(r, cfg)
        return ok(r, dict(records=[], total=0))

    page.route("**/*", lambda r: handle(r, base, route_api))
    page.goto(base + "/admin/ai", wait_until="domcontentloaded")
    key = page.locator(".key-field input[type=password]")
    url = page.get_by_label("接口地址（Base URL）")
    btn = page.get_by_text("重建知识库", exact=True)
    expect(url).to_have_value(cfg["openaiBaseUrl"])

    def start():
        btn.click()
        page.get_by_role("button", name="开始重建").click()
        for _ in range(50):
            if pending:
                break
            page.wait_for_timeout(50)
        assert pending
        return pending.pop()

    first = start()
    url.fill("https://other.example.test/v1")
    key.fill("test-only")
    cfg["ragDocumentCount"] = 21
    ok(first, dict(published=True, documentCount=21))
    expect(btn).to_be_enabled()
    expect(page.locator(".metric-strip dd").last).to_have_text("21")
    # 依次模拟重建后读取失败、重建失败、旧任务被取代。
    for i in range(3):
        req = start()
        if i == 1:
            req.fulfill(
                status=500, json={"code": 500, "message": "test rebuild failure"}
            )
        else:
            ok(req, dict(published=False, status="SUPERSEDED"))
        expect(btn).to_be_enabled()
        expect(key).to_have_value("test-only")
        expect(url).to_have_value("https://other.example.test/v1")
        expect(page.get_by_text("有未保存修改", exact=True)).to_be_visible()
    assert len(gets) == 4 and not writes
    print("RAG rebuild and draft retention passed")
    save = page.get_by_role("button", name="保存配置", exact=True)
    save.click()
    adopt = page.locator(".form-footer").get_by_role("button", name="采用最新配置", exact=True)
    expect(adopt).to_be_visible()
    expect(save).to_be_disabled()
    expect(url).to_have_value("https://other.example.test/v1")
    expect(key).to_have_value("test-only")
    adopt.click()
    page.get_by_role("button", name="保留草稿").click()
    expect(page.get_by_role("dialog", name="采用最新配置")).to_have_count(0)
    expect(key).to_have_value("test-only")
    adopt.click()
    page.locator(".el-message-box").get_by_role("button", name="采用最新配置").click()
    expect(url).to_have_value(cfg["openaiBaseUrl"])
    expect(save).to_be_enabled()
    assert writes == [4]
    print("AI config stale save, draft retention and explicit reset passed")

    cases = page.evaluate(
        (ROOT / "tests" / "stream-cases.js").read_text(encoding="utf8")
    )
    assert cases == 48
    print("流式事件校验通过", cases)


def run(base):
    with sync_playwright() as p:
        browser = p.chromium.launch(
            headless=True, executable_path=os.getenv("CHROMIUM_PATH") or None
        )
        try:
            for check in [check_creator, check_device, check_hot, check_home_interaction,
                          check_home_motion, check_home_entry, check_home_journey, check_ai]:
                page = browser.new_page(
                    viewport={"width": 1450, "height": 945}, service_workers="block"
                )
                page.set_default_timeout(15000)
                errors = []
                page.on("pageerror", lambda error: errors.append(str(error)))
                # 漫游入口需支持访客直接打开，不能依赖测试账号绕过路由守卫。
                if check not in (check_home_entry, check_home_journey):
                    page.add_init_script("""sessionStorage.setItem('Authorization','test-only');
                        sessionStorage.setItem('userInfo',JSON.stringify({userId:1,username:'admin',role:'ADMIN'}))""")
                check(page, base)
                assert not errors, errors
                page.context.close()
        finally:
            browser.close()


def main():
    with socket.socket() as sock:
        sock.bind(("127.0.0.1", 0))
        port = sock.getsockname()[1]
    base = f"http://127.0.0.1:{port}"
    vite = subprocess.Popen(
        [
            "node",
            "node_modules/vite/bin/vite.js",
            "--host",
            "127.0.0.1",
            "--port",
            str(port),
            "--strictPort",
        ],
        cwd=ROOT,
        env=dict(os.environ, VITE_API_BASE_URL="/api/"),
    )
    try:
        for _ in range(100):
            if vite.poll() is not None:
                raise RuntimeError("Vite 启动失败")
            try:
                urllib.request.urlopen(base, timeout=1).close()
                break
            except OSError:
                time.sleep(0.2)
        else:
            raise TimeoutError("Vite 启动超时")
        run(base)
    finally:
        if vite.poll() is None:
            vite.terminate()
            vite.wait(timeout=10)


if __name__ == "__main__":
    main()

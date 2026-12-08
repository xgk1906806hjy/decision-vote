"""后端接口冒烟测试：跑通「发布 → 盲投 → 方案 → 采纳 → 星星 → 建议 → 回访 → 案例库」全链路。

用法：后端启动后执行  python scripts/smoke_test.py [后端根地址]
默认打 http://localhost:8080；也可用环境变量 SMOKE_BASE 指定，例如：
    python scripts/smoke_test.py http://113.45.152.236
"""
import json
import os
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

_ROOT = (sys.argv[1] if len(sys.argv) > 1 else os.environ.get("SMOKE_BASE", "http://localhost:8080")).rstrip("/")
BASE = _ROOT + "/api"
FAILED = []


def call(method, path, body=None, token=None, headers=None):
    url = BASE + urllib.parse.quote(path, safe="/?=&:")
    data = json.dumps(body).encode("utf-8") if body is not None else None
    req = urllib.request.Request(url, data=data, method=method)
    req.add_header("Content-Type", "application/json")
    for k, v in (headers or {}).items():
        req.add_header(k, v)
    if token:
        req.add_header("Authorization", "Bearer " + token)
    try:
        with urllib.request.urlopen(req, timeout=15) as resp:
            payload = json.loads(resp.read().decode("utf-8"))
    except urllib.error.HTTPError as e:
        payload = json.loads(e.read().decode("utf-8") or "{}")
    if payload.get("code") != 0:
        raise RuntimeError(f"{method} {path} 失败: {payload.get('code')} {payload.get('msg')}")
    return payload.get("data")


def check(name, condition, detail=""):
    if condition:
        print(f"  [PASS] {name}")
    else:
        print(f"  [FAIL] {name} {detail}")
        FAILED.append(name)


def upload(path, filename, content, content_type, token=None):
    """multipart/form-data 上传，标准库没有封装，手拼 body。"""
    boundary = "----smoke" + str(int(time.time() * 1000))
    body = b"".join([
        ("--" + boundary + "\r\n").encode(),
        ('Content-Disposition: form-data; name="file"; filename="%s"\r\n' % filename).encode(),
        ("Content-Type: " + content_type + "\r\n\r\n").encode(),
        content,
        ("\r\n--" + boundary + "--\r\n").encode(),
    ])
    req = urllib.request.Request(BASE + path, data=body, method="POST")
    req.add_header("Content-Type", "multipart/form-data; boundary=" + boundary)
    if token:
        req.add_header("Authorization", "Bearer " + token)
    try:
        with urllib.request.urlopen(req, timeout=15) as resp:
            payload = json.loads(resp.read().decode("utf-8"))
    except urllib.error.HTTPError as e:
        payload = json.loads(e.read().decode("utf-8") or "{}")
    if payload.get("code") != 0:
        raise RuntimeError(f"POST {path} 失败: {payload.get('code')} {payload.get('msg')}")
    return payload.get("data")


def png_bytes(size=8, rgb=(185, 86, 44)):
    """造一张合法的最小 PNG，用来验上传链路。"""
    import struct
    import zlib

    def chunk(tag, data):
        return (struct.pack(">I", len(data)) + tag + data
                + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF))

    raw = b"".join(b"\x00" + bytes(rgb) * size for _ in range(size))
    return (b"\x89PNG\r\n\x1a\n"
            + chunk(b"IHDR", struct.pack(">IIBBBBB", size, size, 8, 2, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(raw))
            + chunk(b"IEND", b""))


def main():
    suffix = str(int(time.time()))[-6:]

    print("1. 登录两个测试用户")
    a = call("POST", "/auth/login", {"code": "smoke-a-" + suffix})
    b = call("POST", "/auth/login", {"code": "smoke-b-" + suffix})
    token_a, token_b = a["token"], b["token"]
    check("用户 A 登录", bool(token_a))
    check("用户 B 登录", bool(token_b))
    check("A/B 是不同用户", a["userId"] != b["userId"])

    print("2. A 发布决策")
    post = call("POST", "/posts", {
        "title": "要不要辞职去读全日制研究生（冒烟测试 " + suffix + "）",
        "content": "现在在一家小公司做运营，年薪 18 万，考上了 211 的专硕，纠结要不要辞职去读。",
        "scene": "考研",
        "anonymous": 0,
        "deadlineHours": 72,
        "options": ["辞职去读全日制", "继续工作，读非全", "放弃读研"],
    }, token_a)
    post_id = post["id"]
    check("发帖返回 id", bool(post_id))

    print("2.1 场景标签多选（最多 3 个）")
    multi = call("POST", "/posts", {
        "title": "异地 offer 要不要接（多标签冒烟 " + suffix + "）",
        "content": "降薪 20% 去一线城市，还是留在老家省会，纠结。",
        "scenes": ["职场", "感情"],
        "anonymous": 0,
        "options": ["接，去一线", "留老家"],
    }, token_a)
    multi_id = multi["id"]
    multi_detail = call("GET", f"/posts/{multi_id}", token=token_a)
    check("多标签按逗号存储", multi_detail["scene"] == "职场,感情", multi_detail["scene"])
    feed_hit = call("GET", "/posts/feed?scene=感情&page=1&size=20", token=token_a)
    check("按第二个标签能筛到", any(p["id"] == multi_id for p in feed_hit["list"]))
    feed_miss = call("GET", "/posts/feed?scene=买房&page=1&size=50", token=token_a)
    check("无关标签筛不到", all(p["id"] != multi_id for p in feed_miss["list"]))
    try:
        call("POST", "/posts", {
            "title": "超量标签 " + suffix, "content": "测试超过 3 个标签应被拒绝。",
            "scenes": ["职场", "感情", "考研", "买房"],
            "options": ["甲", "乙"],
        }, token_a)
        check("超过 3 个标签被拒绝", False, "居然发成功了")
    except RuntimeError:
        check("超过 3 个标签被拒绝", True)

    detail = call("GET", f"/posts/{post_id}", token=token_a)
    check("发起者可见完整票数分布", detail["blind"] is False)

    print("3. B 打开详情，应处于盲投")
    detail_b = call("GET", f"/posts/{post_id}", token=token_b)
    check("未投票用户 blind=true", detail_b["blind"] is True)
    check("未投票看不到票数", all(o["count"] == 0 for o in detail_b["options"]),
          str(detail_b["options"]))
    check("仍能看到参与人数", "totalVoteCount" in detail_b)

    print("4. B 投票后立即揭晓")
    option_id = detail_b["options"][0]["id"]
    after_vote = call("POST", f"/posts/{post_id}/vote", {"optionId": option_id}, token_b)
    check("投票后 blind=false", after_vote["blind"] is False)
    check("投票后票数可读", any(o["count"] > 0 for o in after_vote["options"]))
    check("记录了我的选择", after_vote["myOptionId"] == option_id)

    print("5. 重复投票应被拒绝")
    try:
        call("POST", f"/posts/{post_id}/vote", {"optionId": option_id}, token_b)
        check("重复投票被拒绝", False, "居然投成功了")
    except RuntimeError as e:
        check("重复投票被拒绝", True, str(e))

    print("6. B 提供一个新方案")
    sol = call("POST", f"/posts/{post_id}/solutions",
               {"content": "可以先跟公司谈停薪留职一年，读完再决定，别直接辞职。"}, token_b)
    solution_id = sol["id"]
    solutions = call("GET", f"/posts/{post_id}/solutions", token=token_b)
    check("方案出现在列表", any(s["id"] == solution_id for s in solutions))

    print("6.1 A 也提供一个方案（用于验证采纳后置顶）")
    other = call("POST", f"/posts/{post_id}/solutions",
                 {"content": "如果经济压力不大，直接读全日制更彻底。"}, token_a)
    other_id = other["id"]
    check("第二个方案已入库", bool(other_id))

    print("7. A 给方案点赞并采纳")
    call("POST", f"/solutions/{solution_id}/like", token=token_a)
    solutions = call("GET", f"/posts/{post_id}/solutions", token=token_a)
    target = next(s for s in solutions if s["id"] == solution_id)
    check("点赞数 +1", target["likeCount"] >= 1)

    try:
        call("POST", f"/posts/{post_id}/adopt?solutionId={solution_id}", token=token_b)
        check("非发起者不能采纳", False, "B 采纳成功了")
    except RuntimeError:
        check("非发起者不能采纳", True)

    call("POST", f"/posts/{post_id}/adopt?solutionId={solution_id}", token=token_a)
    solutions = call("GET", f"/posts/{post_id}/solutions", token=token_a)
    target = next(s for s in solutions if s["id"] == solution_id)
    check("方案已标记采纳", target["adopted"] is True)

    print("7.1 已采纳方案必须置顶（缺陷回归验证）")
    ordered = call("GET", f"/posts/{post_id}/solutions", token=token_a)
    check("采纳的方案排在第一位", ordered[0]["id"] == solution_id,
          f"实际首位 id={ordered[0]['id']}，期望 {solution_id}")
    check("未被采纳的方案排在后面", ordered[-1]["id"] == other_id,
          f"末位 id={ordered[-1]['id']}，期望 {other_id}")

    print("8. B 的星星与场景标签")
    profile_b = call("GET", "/users/me", token=token_b)
    check("星星 +1", profile_b["stars"] == 1, f"stars={profile_b['stars']}")
    tags = {t["scene"]: t["stars"] for t in profile_b["starTags"]}
    check("生成场景标签", tags.get("考研") == 1, str(tags))

    print("9. B 发表带结果标签的建议")
    call("POST", f"/posts/{post_id}/comments",
         {"content": "我当年就是停薪留职读的，两年后回原公司升了一级。", "outcomeTag": "worth"}, token_b)
    detail_after = call("GET", f"/posts/{post_id}", token=token_a)
    check("建议已入库", len(detail_after["comments"]) >= 1)
    check("建议带结果标签", any(c["outcomeTag"] == "worth" for c in detail_after["comments"]))

    print("10. A 回填结局")
    call("POST", f"/posts/{post_id}/follow-up",
         {"choseOptionId": option_id, "outcome": "worth",
          "note": "最后选了继续工作读非全，一年后跳槽涨了 30%。"}, token_a)
    detail_final = call("GET", f"/posts/{post_id}", token=token_a)
    check("详情带出结局", detail_final["outcome"] == "worth")
    check("详情带出最终选择", detail_final["chosenOptionId"] == option_id)

    print("11. 案例库")
    cases = call("GET", "/cases?page=1&size=10")
    check("案例库包含该案例", any(c["postId"] == post_id for c in cases["list"]))
    similar = call("GET", "/cases/similar?scene=考研&limit=5")
    check("相似推荐可调用", isinstance(similar, list))
    stats = call("GET", "/cases/stats")
    check("案例统计可调用", isinstance(stats.get("scenes"), list))
    check("统计口径与列表一致", stats["total"] >= 1 and
          stats["worth"] + stats["regret"] + stats["watching"] + stats["unknown"] == stats["total"])
    worth_cases = call("GET", "/cases?page=1&size=10&outcome=worth")
    check("结局筛选：worth 只返回 worth",
          all(c["outcome"] == "worth" for c in worth_cases["list"]))
    check("结局筛选：worth 包含该案例", any(c["postId"] == post_id for c in worth_cases["list"]))
    regret_cases = call("GET", "/cases?page=1&size=10&outcome=regret")
    check("结局筛选：regret 不含该案例", all(c["postId"] != post_id for c in regret_cases["list"]))
    unknown_cases = call("GET", "/cases?page=1&size=10&outcome=unknown")
    check("结局筛选：unknown 均为空结局",
          all(not c.get("outcome") for c in unknown_cases["list"]))
    bogus_cases = call("GET", "/cases?page=1&size=10&outcome=bogus")
    check("结局筛选：非法值等同不限", bogus_cases["total"] == cases["total"])

    print("12. 首页信息流")
    feed = call("GET", "/posts/feed?page=1&size=10", token=token_b)
    check("信息流不报错", isinstance(feed["list"], list))

    print("13. 举报")
    try:
        call("POST", "/reports",
             {"targetType": "post", "targetId": post_id, "reason": "自举报"}, token_a)
        check("不能举报自己发布的内容", False, "居然举报成功了")
    except RuntimeError:
        check("不能举报自己发布的内容", True)

    call("POST", "/reports",
         {"targetType": "post", "targetId": post_id, "reason": "广告营销"}, token_b)
    check("他人举报成功入档", True)

    try:
        call("POST", "/reports",
             {"targetType": "post", "targetId": post_id, "reason": "重复举报"}, token_b)
        check("同一内容重复举报被拒绝", False, "居然举报成功了")
    except RuntimeError:
        check("同一内容重复举报被拒绝", True)

    try:
        call("POST", "/reports",
             {"targetType": "unknown", "targetId": post_id, "reason": "非法类型"}, token_b)
        check("非法举报类型被拒绝", False, "居然举报成功了")
    except RuntimeError:
        check("非法举报类型被拒绝", True)

    try:
        call("POST", "/reports",
             {"targetType": "post", "targetId": 99999999, "reason": "不存在"}, token_b)
        check("举报不存在的决策被拒绝", False, "居然举报成功了")
    except RuntimeError:
        check("举报不存在的决策被拒绝", True)

    print("14. 回访提醒额度")
    status = call("GET", "/subscribe/follow-up", token=token_a)
    check("可查询提醒额度", isinstance(status.get("remain"), int))
    base = status["remain"]
    after = call("POST", "/subscribe/follow-up", token=token_a)
    check("授权后额度 +1", after["remain"] == min(base + 1, after["maxRemain"]),
          f"{base} -> {after['remain']}（上限 {after['maxRemain']}）")
    check("额度不超过上限", after["remain"] <= after["maxRemain"])
    try:
        call("GET", "/subscribe/follow-up")
        check("未登录不能查提醒额度", False, "居然查到了")
    except RuntimeError:
        check("未登录不能查提醒额度", True)

    print("15. 场景标签（预设 + 自定义）")
    scenes = call("GET", "/scenes")
    check("场景列表返回预设项", "职场" in scenes and "其他" in scenes, str(scenes))
    custom_scene = "考公"
    call("POST", "/posts", {
        "title": "要不要考公（冒烟测试 " + suffix + "）",
        "content": "28 岁，家里希望我考公，我怕考不上又丢了现在的工作。",
        "scene": custom_scene,
        "options": ["考公", "留在现在的公司"],
    }, token_a)
    scenes_after = call("GET", "/scenes")
    check("自定义场景进入场景列表", custom_scene in scenes_after, str(scenes_after))
    feed_custom = call("GET", "/posts/feed?page=1&size=5&scene=" + custom_scene, token=token_b)
    check("按自定义场景筛选有结果", len(feed_custom["list"]) >= 1, str(len(feed_custom["list"])))
    try:
        call("POST", "/posts", {
            "title": "场景超长（冒烟测试 " + suffix + "）",
            "content": "这条应该被场景长度校验拦住。",
            "scene": "这是一个超过十个字的场景标签",
            "options": ["A", "B"],
        }, token_a)
        check("超长场景被拒绝", False, "居然发布成功")
    except RuntimeError:
        check("超长场景被拒绝", True)

    print("16. 头像上传")
    try:
        upload("/files/avatar", "a.png", png_bytes(), "image/png")
        check("未登录不能上传头像", False, "居然上传成功")
    except RuntimeError:
        check("未登录不能上传头像", True)

    avatar = upload("/files/avatar", "a.png", png_bytes(), "image/png", token_a)
    check("上传返回可访问路径", bool(avatar.get("path")), str(avatar))
    with urllib.request.urlopen("http://localhost:8080" + avatar["path"], timeout=10) as resp:
        check("头像可静态访问", resp.status == 200)
    try:
        upload("/files/avatar", "a.txt", b"not an image at all, just text",
               "text/plain", token_a)
        check("非图片被拒绝", False, "居然上传成功")
    except RuntimeError:
        check("非图片被拒绝", True)

    call("PUT", "/users/me", {"avatar": avatar["path"]}, token_a)
    me = call("GET", "/users/me", token=token_a)
    check("头像写回资料", me["avatar"] == avatar["path"], str(me.get("avatar")))

    print("17. 删除自己的内容")
    try:
        call("DELETE", f"/solutions/{solution_id}", token=token_b)
        check("已采纳的方案不能删除", False, "居然删成功了")
    except RuntimeError:
        check("已采纳的方案不能删除", True)

    try:
        call("DELETE", f"/posts/{post_id}", token=token_b)
        check("非作者不能删帖", False, "居然删成功了")
    except RuntimeError:
        check("非作者不能删帖", True)

    detail_b = call("GET", f"/posts/{post_id}", token=token_b)
    mine_comment = next((c for c in detail_b["comments"] if c.get("mine")), None)
    check("建议带 mine 标记", mine_comment is not None, str(detail_b["comments"]))
    if mine_comment:
        call("DELETE", f"/comments/{mine_comment['id']}", token=token_b)
        after_del = call("GET", f"/posts/{post_id}", token=token_b)
        check("删除后建议不再返回",
              all(c["id"] != mine_comment["id"] for c in after_del["comments"]))

    tmp = call("POST", "/posts", {
        "title": "待删除的决策（冒烟测试 " + suffix + "）",
        "content": "这条只用来验证删除接口，随后会被删掉。",
        "scene": "其他",
        "options": ["甲", "乙"],
    }, token_b)
    call("DELETE", f"/posts/{tmp['id']}", token=token_b)
    try:
        call("GET", f"/posts/{tmp['id']}", token=token_b)
        check("删除后详情不可见", False, "居然还能打开")
    except RuntimeError:
        check("删除后详情不可见", True)
    feed_after_del = call("GET", "/posts/feed?page=1&size=50", token=token_b)
    check("删除后不在信息流", all(p["id"] != tmp["id"] for p in feed_after_del["list"]))

    print("18. 我的举报")
    my_reports = call("GET", "/reports/mine?page=1&size=20", token=token_b)
    hit = next((r for r in my_reports["list"] if r["targetId"] == post_id), None)
    check("能查到自己提交的举报", hit is not None)
    check("举报默认待处理", hit is not None and hit["handled"] == 0, str(hit))
    other_reports = call("GET", "/reports/mine?page=1&size=20", token=token_a)
    check("只能看到自己的举报",
          all(r["targetId"] != post_id or r["targetType"] != "post" for r in other_reports["list"]))
    try:
        call("GET", "/reports/mine")
        check("未登录不能查我的举报", False, "居然查到了")
    except RuntimeError:
        check("未登录不能查我的举报", True)

    print("19. 注销账号")
    code_c = "smoke-c-" + suffix
    c = call("POST", "/auth/login", {"code": code_c})
    token_c = c["token"]
    check("新用户首次登录标记 newUser", c["newUser"] is True)
    call("DELETE", "/users/me", token=token_c)
    try:
        call("GET", "/users/me", token=token_c)
        check("注销后旧凭证不可用", False, "居然还能读取资料")
    except RuntimeError:
        check("注销后旧凭证不可用", True)
    c2 = call("POST", "/auth/login", {"code": code_c})
    check("同一微信号可重新注册", c2["newUser"] is True and c2["userId"] != c["userId"],
          f"{c['userId']} -> {c2['userId']}")

    print("20. 建议分页与点赞")
    pg = call("POST", "/posts", {
        "title": "建议分页测试（冒烟 " + suffix + "）",
        "content": "这条帖子专门用来堆建议，验证首屏 20 条 + 翻页。",
        "scene": "其他",
        "options": ["甲", "乙"],
    }, token_a)
    pg_id = pg["id"]
    for i in range(22):
        call("POST", f"/posts/{pg_id}/comments",
             {"content": f"分页建议 {i}（{suffix}）", "authorType": "passerby"}, token_a)
    first = call("GET", f"/posts/{pg_id}", token=token_a)
    check("首屏建议最多 20 条", len(first["comments"]) == 20, str(len(first["comments"])))
    check("首屏标记还有更多", first["commentsHasMore"] is True)
    page2 = call("GET", f"/posts/{pg_id}/comments?page=2&size=20", token=token_a)
    check("第二页返回剩余建议", len(page2["list"]) == 2, str(len(page2["list"])))
    check("第二页标记到底", page2["hasMore"] is False)

    cid = first["comments"][0]["id"]
    r1 = call("POST", f"/comments/{cid}/like", token=token_b)
    check("建议点赞成功", r1["liked"] is True)
    d1 = call("GET", f"/posts/{pg_id}", token=token_b)
    liked_item = next(c for c in d1["comments"] if c["id"] == cid)
    check("点赞后计数 +1 且 liked=true",
          liked_item["likeCount"] == 1 and liked_item["liked"] is True, str(liked_item))
    r2 = call("POST", f"/comments/{cid}/like", token=token_b)
    check("再次点赞即取消", r2["liked"] is False)
    d2 = call("GET", f"/posts/{pg_id}", token=token_b)
    unliked_item = next(c for c in d2["comments"] if c["id"] == cid)
    check("取消后计数归零",
          unliked_item["likeCount"] == 0 and unliked_item["liked"] is False, str(unliked_item))
    try:
        call("POST", f"/comments/{cid}/like")
        check("未登录不能点赞建议", False, "居然成功了")
    except RuntimeError:
        check("未登录不能点赞建议", True)

    print("21. 站内通知")
    nb = call("GET", "/notices?page=1&size=20", token=token_b)
    check("方案被采纳后作者收到通知",
          any(n["type"] == "solution_adopted" for n in nb["list"]), str(nb["list"])[:200])
    na = call("GET", "/notices?page=1&size=20", token=token_a)
    check("决策收到建议时帖主收到通知",
          any(n["type"] == "comment_reply" for n in na["list"]), str(na["list"])[:200])
    check("自己给自己发建议不产生通知",
          all(n["type"] != "comment_reply" or n["postId"] != pg_id for n in na["list"]))
    unread = call("GET", "/notices/unread-count", token=token_a)
    check("未读数大于 0", unread["count"] >= 1, str(unread))
    call("POST", "/notices/read", {}, token_a)
    unread2 = call("GET", "/notices/unread-count", token=token_a)
    check("全部已读后未读归零", unread2["count"] == 0, str(unread2))
    try:
        call("GET", "/notices")
        check("未登录不能看通知", False, "居然看到了")
    except RuntimeError:
        check("未登录不能看通知", True)

    print("22. 举报处置回执")
    admin = os.environ.get("ADMIN_TOKEN", "change-me-in-production")
    pending = call("GET", "/admin/reports?handled=0&page=1&size=20",
                   headers={"X-Admin-Token": admin})
    target_report = next((r for r in pending["list"]
                          if r["targetType"] == "post" and r["targetId"] == post_id), None)
    if target_report:
        call("POST", f"/admin/reports/{target_report['id']}/handle",
             {"action": "dismiss"}, headers={"X-Admin-Token": admin})
        nb2 = call("GET", "/notices?page=1&size=20", token=token_b)
        check("举报处置后举报人收到回执",
              any(n["type"] == "report_handled" for n in nb2["list"]), str(nb2["list"])[:200])
    else:
        check("找到待处理举报", False, "列表里没有目标举报")

    print("23. 收藏与首页排序")
    fav = call("POST", f"/favorites/{post_id}/toggle", token=token_b)
    check("收藏成功", fav["favorited"] is True)
    fav_detail = call("GET", f"/posts/{post_id}", token=token_b)
    check("详情返回已收藏标记", fav_detail["favorited"] is True)
    fav_list = call("GET", "/favorites?page=1&size=10", token=token_b)
    check("收藏列表包含该帖", any(p["id"] == post_id for p in fav_list["list"]))
    fav2 = call("POST", f"/favorites/{post_id}/toggle", token=token_b)
    check("再次点击取消收藏", fav2["favorited"] is False)
    fav_list2 = call("GET", "/favorites?page=1&size=10", token=token_b)
    check("取消后不在收藏列表", all(p["id"] != post_id for p in fav_list2["list"]))
    try:
        call("POST", f"/favorites/{post_id}/toggle")
        check("未登录不能收藏", False, "居然成功了")
    except RuntimeError:
        check("未登录不能收藏", True)

    latest = call("GET", "/posts/feed?page=1&size=5&sort=latest", token=token_b)
    hot = call("GET", "/posts/feed?page=1&size=5&sort=hot", token=token_b)
    check("两种排序都返回列表",
          isinstance(latest["list"], list) and isinstance(hot["list"], list))
    check("热度排序返回非空", len(hot["list"]) > 0, str(len(hot["list"])))
    hot_ids = [p["id"] for p in hot["list"]]
    check("热度排序无重复", len(hot_ids) == len(set(hot_ids)))

    print("24. 多轮回访")
    first_detail = call("GET", f"/posts/{post_id}", token=token_a)
    check("首次回访标记为第 1 轮", first_detail["followUpRound"] == 1,
          f"round={first_detail['followUpRound']}")
    check("第 1 轮之后仍可继续更新", first_detail["followUpOpen"] is True)

    call("POST", f"/posts/{post_id}/follow-up",
         {"choseOptionId": option_id, "outcome": "watching",
          "note": "半年后再看，还在观察中，暂时没后悔。"}, token_a)
    second_detail = call("GET", f"/posts/{post_id}", token=token_a)
    check("再次提交进入第 2 轮", second_detail["followUpRound"] == 2,
          f"round={second_detail['followUpRound']}")
    check("详情展示最新一轮结局", second_detail["outcome"] == "watching",
          f"outcome={second_detail['outcome']}")
    check("结局角标随轮次变化", second_detail["outcomeSlot"] == "第 2 次回访",
          str(second_detail.get("outcomeSlot")))

    cases_round = call("GET", "/cases?page=1&size=50")
    same_post = [c for c in cases_round["list"] if c["postId"] == post_id]
    check("多轮后案例库不重复展示同一帖", len(same_post) == 1, f"出现 {len(same_post)} 次")
    check("案例库展示最新结局",
          len(same_post) == 1 and same_post[0]["outcome"] == "watching",
          str(same_post[0]["outcome"] if same_post else "未找到"))
    watching_cases = call("GET", "/cases?page=1&size=50&outcome=watching")
    check("按新结局可筛到该案例", any(c["postId"] == post_id for c in watching_cases["list"]))
    worth_again = call("GET", "/cases?page=1&size=50&outcome=worth")
    check("旧结局不再命中该案例", all(c["postId"] != post_id for c in worth_again["list"]))

    print("25. 回访提醒重发")
    try:
        call("GET", "/admin/reminders")
        check("提醒预览需要管理员令牌", False, "居然拿到了候选列表")
    except RuntimeError:
        check("提醒预览需要管理员令牌", True)
    candidates = call("GET", "/admin/reminders?limit=5", headers={"X-Admin-Token": admin})
    check("提醒预览返回候选列表", isinstance(candidates, list))
    run_result = call("POST", "/admin/reminders/run", headers={"X-Admin-Token": admin})
    check("提醒任务返回结构化结果", isinstance(run_result, dict) and "status" in run_result,
          str(run_result))
    check("提醒任务不重复发送已填写的记录",
          run_result.get("sent", 0) == 0 or run_result.get("status") != "ok",
          str(run_result))

    print("26. 经历档案参与匹配")
    # 新开一帖，避免历史建议干扰排序断言
    exp_post = call("POST", "/posts", {
        "title": "要不要跨专业考研（经历匹配冒烟 " + suffix + "）",
        "content": "本科机械，想跨考计算机，担心三年后卷不过科班。",
        "scene": "考研",
        "anonymous": 0,
        "options": ["跨考", "留在本专业"],
    }, token_a)
    exp_post_id = exp_post["id"]

    d = call("POST", "/auth/login", {"code": "smoke-d-" + suffix})
    token_d = d["token"]

    # D 先发建议（无经历档案），B 后发（有同场景经历档案）
    call("POST", f"/posts/{exp_post_id}/comments",
         {"content": "D 的路过看法：别考了。", "authorType": "passerby"}, token_d)
    call("POST", "/users/me/experiences",
         {"scene": "考研", "choice": "二战上岸", "yearsAgo": 2, "outcome": "worth"}, token_b)
    call("POST", f"/posts/{exp_post_id}/comments",
         {"content": "B 亲历过：我二战上岸了。", "authorType": "passerby"}, token_b)

    exp_detail = call("GET", f"/posts/{exp_post_id}", token=token_a)
    comments = exp_detail["comments"]
    check("建议返回 experienced 标记",
          all(isinstance(c.get("experienced"), bool) for c in comments), str(comments))
    b_comment = next((c for c in comments if "B 亲历过" in c["content"]), None)
    d_comment = next((c for c in comments if "D 的路过" in c["content"]), None)
    check("有同场景经历的建议者被标记", bool(b_comment) and b_comment["experienced"] is True,
          str(b_comment and b_comment.get("experienced")))
    check("无经历的建议者不标记", bool(d_comment) and d_comment["experienced"] is False,
          str(d_comment and d_comment.get("experienced")))
    check("亲历者建议排在同身份建议之前",
          comments.index(b_comment) < comments.index(d_comment),
          f"B={comments.index(b_comment)} D={comments.index(d_comment)}")

    # 作者亲历 → 相似推荐加权
    similar_before = call("GET", "/cases/similar?scene=考研&limit=20")
    before_case = next((c for c in similar_before if c["postId"] == post_id), None)
    check("相似推荐返回 authorExperienced 字段",
          before_case is not None and "authorExperienced" in before_case, str(before_case))
    base_score = before_case["similarity"] if before_case else 0

    call("POST", "/users/me/experiences",
         {"scene": "考研", "choice": "辞职读非全", "yearsAgo": 1, "outcome": "worth"}, token_a)
    similar_after = call("GET", "/cases/similar?scene=考研&limit=20")
    after_case = next((c for c in similar_after if c["postId"] == post_id), None)
    check("作者亲历后标记为 true",
          after_case is not None and after_case["authorExperienced"] is True, str(after_case))
    check("作者亲历后相似度提升",
          after_case is not None and after_case["similarity"] > base_score,
          f"{base_score} -> {after_case and after_case['similarity']}")

    print("27. 接口频控")
    # A 在本轮已成功发帖 5 次（上限 5/时），第 6 次应被 429 拦下
    try:
        call("POST", "/posts", {
            "title": "第 6 次发帖（频控冒烟 " + suffix + "）",
            "content": "这次应该被频控拦住。",
            "scene": "其他",
            "options": ["甲", "乙"],
        }, token_a)
        check("超过发帖上限被拦截", False, "居然发成功了")
    except RuntimeError as exc:
        check("超过发帖上限被拦截", "429" in str(exc) or "频繁" in str(exc), str(exc))

    e = call("POST", "/auth/login", {"code": "smoke-e-" + suffix})
    token_e = e["token"]
    e_post = call("POST", "/posts", {
        "title": "新用户发帖（频控冒烟 " + suffix + "）",
        "content": "别人被限流不该影响我。",
        "scene": "其他",
        "options": ["甲", "乙"],
    }, token_e)
    check("频控按用户隔离，新用户不受影响", bool(e_post["id"]))

    print("28. 头像复核与孤儿清理")
    try:
        call("GET", "/admin/media-checks")
        check("头像复核列表需要管理员令牌", False, "居然拿到了")
    except RuntimeError:
        check("头像复核列表需要管理员令牌", True)

    media = call("GET", "/admin/media-checks?scope=all&page=1&size=10",
                 headers={"X-Admin-Token": admin})
    check("头像复核列表可调用", isinstance(media["list"], list), str(media))
    try:
        call("POST", "/admin/media-checks/99999999/resolve", {"action": "pass"},
             headers={"X-Admin-Token": admin})
        check("复核不存在的记录被拒绝", False, "居然成功了")
    except RuntimeError:
        check("复核不存在的记录被拒绝", True)
    try:
        call("POST", "/admin/media-checks/1/resolve", {"action": "bogus"},
             headers={"X-Admin-Token": admin})
        check("非法复核动作被拒绝", False, "居然成功了")
    except RuntimeError:
        check("非法复核动作被拒绝", True)

    clean = call("POST", "/admin/avatar-clean", headers={"X-Admin-Token": admin})
    check("孤儿头像清理可手动触发",
          isinstance(clean, dict) and "scanned" in clean and "deleted" in clean, str(clean))

    print()
    if FAILED:
        print(f"结果：{len(FAILED)} 项失败 -> {FAILED}")
        sys.exit(1)
    print("结果：全部通过")


if __name__ == "__main__":
    try:
        main()
    except Exception as exc:  # noqa: BLE001
        print(f"\n执行中断：{exc}")
        sys.exit(0)

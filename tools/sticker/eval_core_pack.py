#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""离线评测内置表情包的检索链路（不需要 Android / JDK）。

复刻 app/src/main/java/com/kingzcheung/xime/sticker/StickerLexicalIndex.kt 的
归一化 + 口语去噪 + 打分逻辑，对一组口语查询算 Recall@5 / MRR@5。
这里的相关性标注是“这条话应该出哪张图”，用来验证别名覆盖和排序是否跑通，
最终效果仍要用真实用户查询集复核。

运行：
    python tools/sticker/eval_core_pack.py
"""

from __future__ import annotations

import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
INDEX = ROOT / "app" / "src" / "main" / "assets" / "stickers" / "core" / "index.json"

# 与 StickerTextNormalizer.FILLERS 保持一致；改那边时这里也要改。
FILLERS = (
    "真的", "真是", "感觉", "有点", "一下", "简直", "实在", "特别", "非常", "超级",
    "怎么", "这么", "那么", "这个", "那个", "什么", "好像", "可能", "应该",
    "我", "你", "他", "她", "它", "好", "太", "很", "真", "的", "了", "啊", "呀",
    "吧", "呢", "吗", "嘛", "哦", "噢", "喔", "额", "呃", "嗯", "就", "都", "也",
    "还", "又", "是", "得", "着", "过", "个", "们",
)

# 查询 -> 期望的表情包 id。覆盖常见口语、拼音缩写、英文和带语气词的句子。
QUERIES: list[tuple[str, str]] = [
    ("无语", "wuyu"),
    ("我真的无语了", "wuyu"),
    ("好无语啊", "wuyu"),
    ("裂开", "wuyu"),
    ("wuyu", "wuyu"),
    ("笑死", "xiaosi"),
    ("笑死我了哈哈哈", "xiaosi"),
    ("太好笑了", "xiaosi"),
    ("xswl", "xiaosi"),
    ("好耶", "haoye"),
    ("太好了吧", "haoye"),
    ("收到", "shoudao"),
    ("好的没问题", "shoudao"),
    ("在吗", "zaima"),
    ("在不在", "zaima"),
    ("晚安", "wanan"),
    ("我要睡了", "wanan"),
    ("早安", "zaoan"),
    ("早上好", "zaoan"),
    ("谢谢", "xiexie"),
    ("真的谢谢你啊", "xiexie"),
    ("谢谢老板", "xiexielaoban"),
    ("对不起", "duibuqi"),
    ("不好意思", "duibuqi"),
    ("加油", "jiayou"),
    ("你可以的", "jiayou"),
    ("抱抱", "baobao"),
    ("摸摸头", "baobao"),
    ("恭喜", "gongxi"),
    ("生日快乐", "shengri"),
    ("新年快乐", "xinnian"),
    ("下班了", "xiaban"),
    ("摸鱼", "moyu"),
    ("不想上班", "moyu"),
    ("加班", "jiaban"),
    ("吃饭了", "chifan"),
    ("好饿", "chifan"),
    ("困", "kun"),
    ("破防了", "pofang"),
    ("摆烂", "bailan"),
    ("就这", "jiuzhe"),
    ("离谱", "lipu"),
    ("牛", "niu"),
    ("666", "niu"),
    ("服了", "fule"),
    ("救命", "jiuming"),
    ("没事", "meishi"),
    ("懂了", "dongle"),
    ("可以", "keyi"),
    ("不行", "buxing"),
    ("稳了", "wen"),
    ("好家伙", "haojiahuo"),
    ("完蛋", "wandan"),
    ("可恶", "keewu"),
    ("害羞", "haixiu"),
    ("鼓掌", "guzhang"),
    ("问号", "wenhao"),
]


def normalize(text: str) -> str:
    return "".join(
        ch.lower()
        for ch in text
        if re.fullmatch(r"[A-Za-z0-9\u4e00-\u9fff]", ch)
    )


def lean(text: str) -> str:
    value = normalize(text)
    if len(value) <= 2:
        return value
    for filler in FILLERS:
        value = value.replace(filler, "")
    return value


def query_variants(text: str) -> list[str]:
    normalized = normalize(text)
    if not normalized:
        return []
    short = lean(normalized)
    return [normalized] if not short or short == normalized else [normalized, short]


def bigram_similarity(a: str, b: str) -> float:
    if len(a) < 2 or len(b) < 2:
        return 0.0
    left = {a[i:i + 2] for i in range(len(a) - 1)}
    right = {b[i:i + 2] for i in range(len(b) - 1)}
    if not left or not right:
        return 0.0
    return 2.0 * len(left & right) / (len(left) + len(right))


def match_score(phrase: str, query: str) -> float:
    if phrase == query:
        return 1.0
    shorter, longer = min(len(phrase), len(query)), max(len(phrase), len(query))
    ratio = shorter / longer
    if phrase.startswith(query) or query.startswith(phrase):
        return 0.70 + 0.20 * ratio
    if phrase in query or query in phrase:
        return 0.48 + 0.35 * ratio
    similarity = bigram_similarity(phrase, query)
    return 0.45 * similarity if similarity >= 0.62 else 0.0


def score(sticker: dict, variants: list[str]) -> float:
    best = 0.0
    fields = [
        (sticker["text"], 1.0),
        *((alias, 1.0) for alias in sticker["aliases"]),
        *((tag, 0.95) for tag in sticker["tags"]),
        (sticker["emotion"], 0.8),
        (sticker["intent"], 0.8),
        (sticker["caption"], 0.55),
        (sticker["ocr"], 0.55),
    ]
    for phrase, weight in fields:
        normalized = normalize(phrase)
        if not normalized:
            continue
        for query in variants:
            best = max(best, match_score(normalized, query) * weight)
    return best + min(max(sticker["popularity"], 0.0), 1.0) * 0.04 if best > 0 else 0.0


def rank(stickers: list[dict], query: str, limit: int = 5) -> list[dict]:
    variants = query_variants(query)
    if not variants:
        return []
    scored = [(s, score(s, variants)) for s in stickers]
    scored = [pair for pair in scored if pair[1] > 0]
    scored.sort(key=lambda pair: (-pair[1], -pair[0]["popularity"], pair[0]["text"]))
    return [item for item, _ in scored[:limit]]


def main() -> int:
    index = json.loads(INDEX.read_text(encoding="utf-8"))
    stickers = index["stickers"]
    hits = 0
    reciprocal = 0.0
    misses: list[str] = []
    for query, expected in QUERIES:
        ids = [item["id"] for item in rank(stickers, query)]
        if expected in ids:
            hits += 1
            reciprocal += 1.0 / (ids.index(expected) + 1)
        else:
            misses.append(f"{query} -> {expected} (got {ids})")
    total = len(QUERIES)
    print(f"index: {len(stickers)} stickers, {total} queries")
    print(f"Recall@5: {hits / total:.3f}")
    print(f"MRR@5:    {reciprocal / total:.3f}")
    if misses:
        print("misses:")
        for miss in misses:
            print("  " + miss)
    return 0 if not misses else 1


if __name__ == "__main__":
    sys.exit(main())

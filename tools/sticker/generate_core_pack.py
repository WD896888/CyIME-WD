#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""生成 WDIME 内置图片表情包（原创素材，CC0-1.0）。

运行：
    python tools/sticker/generate_core_pack.py

输出：
    app/src/main/assets/stickers/core/
        index.json
        version.txt
        LICENSE.txt
        stickers/*.webp

所有图案都由 Pillow 现场绘制，不包含影视截图、动漫角色、明星肖像或网络二创，
可以随安装包分发。每张图的 aliases 是检索召回的主力，新增素材时照着下面的
STICKERS 表补一条即可。
"""

from __future__ import annotations

import json
import math
import os
import random
import sys
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter, ImageFont

ROOT = Path(__file__).resolve().parents[2]
OUT = ROOT / "app" / "src" / "main" / "assets" / "stickers" / "core"
IMAGE_DIR = OUT / "stickers"
PACK_VERSION = "1.0.0"

SIZE = 512
CORNER = 84
FONT_BOLD = Path(r"C:\Windows\Fonts\msyhbd.ttc")
FONT_REGULAR = Path(r"C:\Windows\Fonts\msyh.ttc")
FONT_FALLBACK = Path(r"C:\Windows\Fonts\simhei.ttf")

# 背景：上、下、点缀色
PALETTES = [
    ("#FF8A7A", "#FF5E7E", "#FFE3A3"),
    ("#57D9A3", "#1FAE8C", "#D7FFE9"),
    ("#6EC6FF", "#3F7CFF", "#DDEBFF"),
    ("#B79CFF", "#7C5CFF", "#F0E6FF"),
    ("#FFC65C", "#FF8A3D", "#FFF2C7"),
    ("#FF9AC2", "#F25C9C", "#FFE0ED"),
    ("#64748B", "#334155", "#CBD5E1"),
    ("#A3E635", "#4D9E22", "#ECFCCB"),
    ("#D6B896", "#A97C50", "#FFF4E0"),
    ("#5EEAD4", "#0891B2", "#D7FFFB"),
    ("#FB7185", "#BE123C", "#FFE4E6"),
    ("#60A5FA", "#1E3A8A", "#DBEAFE"),
]

# id, 主文案, 小字, 表情, 点缀, 元数据, 别名
STICKERS = [
    dict(id="wuyu", text="无语", sub="SPEECHLESS", face="deadpan", prop="sweat",
         emotion="无语", intent="吐槽", series="情绪", tags=["无语", "无语子", "沉默", "吐槽"],
         caption="一张写着无语的日常反应卡，适合不知道说什么的时候。",
         aliases=["无语", "无语了", "好无语", "我无语了", "无语子", "真的无语", "无语死",
                  "裂开", "麻了", "服了", "汗", "汗流浃背", "沉默", "说不出话", "真的会谢",
                  "栓q", "wuyu", "speechless", "离大谱", "离谱", "无话可说", "我服了"]),
    dict(id="xiaosi", text="笑死", sub="LOL", face="laugh", prop="sparkle",
         emotion="开心", intent="附和", series="情绪", tags=["笑死", "哈哈", "好笑", "绷不住"],
         caption="笑到打滚的反应卡，用来接梗、附和和表达好笑。",
         aliases=["笑死", "笑死我了", "哈哈哈", "哈哈哈", "哈哈", "太好笑了", "好笑", "绷不住了",
                  "乐", "xswl", "hhh", "笑不活了", "笑疯", "笑麻了", "蚌埠住了", "233", "草",
                  "好搞笑", "逗死我了", "笑出声", "绷不住", "你逗我", "lol", "hahaha"]),
    dict(id="haoye", text="好耶", sub="YAY", face="happy", prop="star",
         emotion="开心", intent="庆祝", series="情绪", tags=["好耶", "开心", "太好了", "棒"],
         caption="开心庆祝的反应卡，适合好消息、成功和值得高兴的事。",
         aliases=["好耶", "太好了", "太棒了", "棒", "赞", "好棒", "开心", "高兴", "爽", "赢了",
                  "成功了", "耶", "yes", "nice", "好耶耶", "太开心了", "真棒", "给力", "好幸福"]),
    dict(id="shoudao", text="收到", sub="ROGER", face="ok", prop="check",
         emotion="确认", intent="应答", series="职场", tags=["收到", "好的", "ok", "没问题"],
         caption="爽快应答的反应卡，收到通知、答应请求时用。",
         aliases=["收到", "好的", "好", "ok", "okay", "行", "可以", "没问题", "明白", "了解",
                  "晓得了", "知道了", "得嘞", "妥", "安排", "收到收到", "遵命", "没问题啊",
                  "莫问题", "中", "好嘞"]),
    dict(id="zaima", text="在吗", sub="HELLO", face="hello", prop="question",
         emotion="问候", intent="招呼", series="日常", tags=["在吗", "在不在", "你好", "人呢"],
         caption="轻轻戳一下对方的问候卡。",
         aliases=["在吗", "在不在", "在么", "人呢", "有人吗", "喂", "你好", "hello", "hi",
                  "滴滴", "戳一戳", "在干嘛", "在不在啊", "理我一下", "出来", "冒泡", "哈喽"]),
    dict(id="wanan", text="晚安", sub="GOOD NIGHT", face="sleepy", prop="moon",
         emotion="困倦", intent="道别", series="日常", tags=["晚安", "睡了", "困", "拜拜"],
         caption="关灯睡觉的晚安卡。",
         aliases=["晚安", "睡了", "睡觉了", "困了", "好困", "我要睡了", "拜拜", "再见", "明天见",
                  "晚安啦", "安", "goodnight", "眯了", "去睡了", "睡觉觉", "该睡了", "困死"]),
    dict(id="zaoan", text="早安", sub="GOOD MORNING", face="happy", prop="sun",
         emotion="开心", intent="问候", series="日常", tags=["早安", "早上好", "起床", "新的一天"],
         caption="带太阳的早安卡，开启新的一天。",
         aliases=["早安", "早上好", "早", "起床了", "新的一天", "早上好呀", "goodmorning",
                  "早啊", "醒了", "起床啦", "早安呀", "早上好鸭", "又是新的一天"]),
    dict(id="xiexie", text="谢谢", sub="THANK YOU", face="happy", prop="heart",
         emotion="感谢", intent="感谢", series="日常", tags=["谢谢", "感谢", "多谢", "感恩"],
         caption="真诚道谢的反应卡。",
         aliases=["谢谢", "谢谢你", "感谢", "多谢", "谢了", "3q", "thx", "thanks", "感谢感谢",
                  "谢谢老板", "谢谢啦", "感恩", "谢谢您", "多亏你", "谢谢哈", "thankyou"]),
    dict(id="duibuqi", text="对不起", sub="SORRY", face="sad", prop="sweat",
         emotion="抱歉", intent="道歉", series="日常", tags=["对不起", "抱歉", "我错了", "原谅"],
         caption="低头认错的道歉卡。",
         aliases=["对不起", "抱歉", "不好意思", "我的错", "我错了", "原谅我", "sorry", "骚瑞",
                  "对不起嘛", "惭愧", "是我不好", "别生气", "赔罪", "对不住", "我道歉"]),
    dict(id="jiayou", text="加油", sub="FIGHTING", face="determined", prop="lightning",
         emotion="鼓励", intent="鼓励", series="日常", tags=["加油", "冲", "努力", "你可以"],
         caption="打气鼓劲的反应卡。",
         aliases=["加油", "冲", "冲冲冲", "你可以的", "干就完了", "奥利给", "努力", "奋斗",
                  "加把劲", "支棱起来", "坚持", "fighting", "冲鸭", "你可以", "别放弃", "打起精神"]),
    dict(id="baobao", text="抱抱", sub="HUG", face="hug", prop="heart",
         emotion="安慰", intent="安慰", series="日常", tags=["抱抱", "安慰", "摸摸头", "别难过"],
         caption="张开手的抱抱卡，用来安慰对方。",
         aliases=["抱抱", "抱抱你", "抱一下", "安慰", "摸摸头", "别难过", "心疼", "我在",
                  "贴贴", "亲亲", "hug", "抱", "抱抱嘛", "给个抱抱", "不难过", "有我呢"]),
    dict(id="gongxi", text="恭喜", sub="CONGRATS", face="star", prop="confetti",
         emotion="开心", intent="祝贺", series="祝福", tags=["恭喜", "祝贺", "厉害", "666"],
         caption="星星眼祝贺卡，适合好消息和好成绩。",
         aliases=["恭喜", "恭喜恭喜", "祝贺", "太厉害了", "牛", "牛逼", "666", "厉害", "强",
                  "膜拜", "大佬", "绝了", "优秀", "nb", "yyds", "太强了", "恭喜发财", "好厉害"]),
    dict(id="shengri", text="生日快乐", sub="HAPPY BIRTHDAY", face="happy", prop="confetti",
         emotion="开心", intent="祝福", series="节日", tags=["生日快乐", "生日", "祝福", "蛋糕"],
         caption="生日祝福卡，带彩带和星星。",
         aliases=["生日快乐", "生日", "生日祝福", "祝你生日快乐", "happybirthday", "寿星",
                  "过生日", "蛋糕", "生日粗卡", "生日开心", "又长大一岁", "birthday"]),
    dict(id="xinnian", text="新年快乐", sub="HAPPY NEW YEAR", face="happy", prop="confetti",
         emotion="开心", intent="祝福", series="节日", tags=["新年快乐", "新年", "春节", "祝福"],
         caption="新年祝福卡，红红火火。",
         aliases=["新年快乐", "新年", "春节", "过年", "新春快乐", "happynewyear", "拜年",
                  "恭喜发财", "红包拿来", "新年好", "兔年快乐", "龙年快乐", "岁岁平安"]),
    dict(id="zhoumo", text="周末快乐", sub="HAPPY WEEKEND", face="happy", prop="sun",
         emotion="开心", intent="祝福", series="节日", tags=["周末", "周末快乐", "休息", "放假"],
         caption="周末放松的祝福卡。",
         aliases=["周末快乐", "周末", "周末愉快", "放假", "休息", "happyweekend", "周六",
                  "周日", "礼拜天", "休息日", "周末啦", "周末好"]),
    dict(id="kaigong", text="开工大吉", sub="GOOD LUCK", face="determined", prop="lightning",
         emotion="鼓励", intent="祝福", series="职场", tags=["开工", "开工大吉", "上班", "好运"],
         caption="开工第一天的讨彩头卡。",
         aliases=["开工大吉", "开工", "开工啦", "新年开工", "上班第一天", "大吉大利", "好运",
                  "开张", "开门红", "事业顺利", "工作顺利", "升职加薪"]),
    dict(id="xiaban", text="下班", sub="OFF WORK", face="happy", prop="sparkle",
         emotion="开心", intent="告别", series="职场", tags=["下班", "收工", "溜了", "回家"],
         caption="终于下班的快乐反应卡。",
         aliases=["下班", "下班了", "收工", "溜了", "走了", "拜拜了", "回家", "摸鱼结束",
                  "解放", "终于下班", "下班啦", "我先走了", "打卡下班", "offwork"]),
    dict(id="moyu", text="摸鱼", sub="SLACKING", face="smug", prop="sparkle",
         emotion="调皮", intent="自嘲", series="职场", tags=["摸鱼", "划水", "偷懒", "上班"],
         caption="上班偷偷摸鱼的自嘲卡。",
         aliases=["摸鱼", "划水", "偷懒", "不想上班", "上班好累", "打工人", "搬砖", "牛马",
                  "打工", "累", "摸鱼中", "带薪摸鱼", "上班摸鱼", "不想干活", "混日子"]),
    dict(id="jiaban", text="加班", sub="OVERTIME", face="tired", prop="moon",
         emotion="疲惫", intent="自嘲", series="职场", tags=["加班", "熬夜", "累", "打工人"],
         caption="深夜还在工位的加班卡。",
         aliases=["加班", "又加班", "996", "熬夜", "打工人的命", "好惨", "惨", "累死了",
                  "加班费", "加到几点", "还没下班", "夜深了", "苦命", "牛马", "无偿加班"]),
    dict(id="chifan", text="吃饭", sub="TIME TO EAT", face="happy", prop="sparkle",
         emotion="期待", intent="邀约", series="日常", tags=["吃饭", "干饭", "饿了", "吃什么"],
         caption="到点干饭的快乐卡。",
         aliases=["吃饭", "吃饭了", "干饭", "饿了", "好饿", "吃什么", "中午吃什么", "晚上吃什么",
                  "干饭人", "炫饭", "开饭", "饭点", "吃啥", "去吃饭", "饿了饿了", "food"]),
    dict(id="kun", text="困", sub="SLEEPY", face="sleepy", prop="z",
         emotion="困倦", intent="自嘲", series="情绪", tags=["困", "想睡觉", "打哈欠", "睡不醒"],
         caption="眼皮打架的困倦卡。",
         aliases=["困", "好困", "困了", "想睡觉", "睁不开眼", "困死", "打哈欠", "睡不醒",
                  "没睡好", "瞌睡", "困成狗", "想躺", "sleepy", "眼睛睁不开"]),
    dict(id="pofang", text="破防", sub="EMOTIONAL DAMAGE", face="cry", prop="tear",
         emotion="难过", intent="自嘲", series="情绪", tags=["破防", "想哭", "难受", "委屈"],
         caption="绷不住了的破防卡。",
         aliases=["破防", "破防了", "绷不住", "泪目", "想哭", "难受", "心碎", "扎心", "哭了",
                  "呜呜", "委屈", "emo", "伤心", "难过", "破大防", "眼泪止不住"]),
    dict(id="bailan", text="摆烂", sub="GIVING UP", face="deadpan", prop="sweat",
         emotion="摆烂", intent="自嘲", series="情绪", tags=["摆烂", "躺平", "放弃", "算了"],
         caption="彻底摆烂的躺平卡。",
         aliases=["摆烂", "摆烂了", "躺平", "不想努力", "放弃", "爱咋咋地", "随便吧", "无所谓",
                  "算了", "开摆", "摆烂中", "躺了", "不干了", "毁灭吧"]),
    dict(id="jiuzhe", text="就这", sub="THAT'S IT?", face="smug", prop="question",
         emotion="不屑", intent="吐槽", series="情绪", tags=["就这", "一般", "失望", "不过如此"],
         caption="略带挑衅的“就这”反应卡。",
         aliases=["就这", "就这啊", "一般", "不行啊", "弱", "菜", "不过如此", "没意思", "失望",
                  "就这水平", "也一般", "没啥感觉", "就这？", "差点意思"]),
    dict(id="lipu", text="离谱", sub="ABSURD", face="surprised", prop="question",
         emotion="震惊", intent="吐槽", series="情绪", tags=["离谱", "什么鬼", "震惊", "离大谱"],
         caption="看到离谱操作时的震惊卡。",
         aliases=["离谱", "离大谱", "太离谱了", "什么鬼", "离谱他妈给离谱开门", "震惊", "离谱到家了",
                  "离谱啊", "这也行", "开眼了", "活久见", "离谱玩意", "真的假的"]),
    dict(id="niu", text="牛", sub="AWESOME", face="star", prop="star",
         emotion="佩服", intent="夸赞", series="情绪", tags=["牛", "厉害", "666", "大佬"],
         caption="真心佩服的夸赞卡。",
         aliases=["牛", "牛逼", "牛啊", "太牛了", "666", "厉害", "强啊", "大佬", "膜拜", "绝了",
                  "神", "天才", "牛批", "太强了", "yyds", "永远的神", "佩服"]),
    dict(id="fule", text="服了", sub="I'M DONE", face="defeated", prop="sweat",
         emotion="无奈", intent="吐槽", series="情绪", tags=["服了", "认输", "跪了", "你赢了"],
         caption="被对方打败的服气卡。",
         aliases=["服了", "我服了", "服气", "甘拜下风", "认输", "跪了", "你赢了", "真服了",
                  "服服帖帖", "我认输", "算你狠", "败给你了", "服了你了"]),
    dict(id="jiuming", text="救命", sub="HELP", face="help", prop="sweat",
         emotion="着急", intent="求助", series="情绪", tags=["救命", "帮帮我", "受不了", "急"],
         caption="十万火急的求助卡。",
         aliases=["救命", "救救孩子", "帮帮我", "救命啊", "顶不住", "受不了", "要命", "急",
                  "十万火急", "help", "sos", "救救我", "快救救", "撑不住了", "急急急"]),
    dict(id="meishi", text="没事", sub="IT'S FINE", face="calm", prop="heart",
         emotion="平静", intent="安慰", series="日常", tags=["没事", "没关系", "别担心", "放心"],
         caption="让对方放心的“没事”卡。",
         aliases=["没事", "没事的", "没关系", "不要紧", "小问题", "别担心", "放心", "我没事",
                  "问题不大", "不用担心", "no problem", "没事没事", "还好", "不必在意"]),
    dict(id="dongle", text="懂了", sub="GOT IT", face="ok", prop="check",
         emotion="明白", intent="应答", series="日常", tags=["懂了", "明白", "原来如此", "学到了"],
         caption="恍然大悟的“懂了”卡。",
         aliases=["懂了", "明白了", "原来如此", "学到了", "悟了", "懂了懂了", "受教", "知道了",
                  "soga", "哦哦", "恍然大悟", "原来是这样", "get到了", "理解了"]),
    dict(id="budong", text="不懂", sub="CONFUSED", face="confused", prop="question",
         emotion="疑惑", intent="提问", series="情绪", tags=["不懂", "看不懂", "什么意思", "迷惑"],
         caption="满头问号的“不懂”卡。",
         aliases=["不懂", "看不懂", "啥意思", "什么意思", "迷惑", "疑惑", "问号", "懵逼", "啊这",
                  "不理解", "没看懂", "什么情况", "why", "疑问", "问号脸", "搞不懂"]),
    dict(id="keyi", text="可以", sub="OKAY", face="ok", prop="check",
         emotion="确认", intent="同意", series="日常", tags=["可以", "行", "没问题", "安排"],
         caption="痛快答应的“可以”卡。",
         aliases=["可以", "行", "没问题", "能行", "中", "好使", "靠谱", "安排", "就这么办",
                  "可以可以", "当然可以", "没问题啊", "准了", "批了", "同意"]),
    dict(id="buxing", text="不行", sub="NO", face="no", prop="cross",
         emotion="拒绝", intent="拒绝", series="日常", tags=["不行", "不可以", "拒绝", "达咩"],
         caption="干脆拒绝的“不行”卡。",
         aliases=["不行", "不可以", "不能", "拒绝", "达咩", "不要", "算了", "免谈", "no",
                  "不行不行", "想都别想", "没门", "不可以哦", "拒绝", "不行啊", "不可以呀"]),
    dict(id="buyao", text="不要", sub="DON'T", face="no", prop="cross",
         emotion="拒绝", intent="拒绝", series="日常", tags=["不要", "别", "住手", "达咩"],
         caption="紧急叫停的“不要”卡。",
         aliases=["不要", "别", "停", "住手", "打住", "别这样", "达咩", "雅蠛蝶", "不要啊",
                  "使不得", "别别别", "停下", "不可以", "nonono", "住口"]),
    dict(id="chong", text="冲", sub="GO", face="determined", prop="lightning",
         emotion="热血", intent="鼓励", series="情绪", tags=["冲", "上", "出发", "干"],
         caption="说走就走的热血冲刺卡。",
         aliases=["冲", "冲了", "冲啊", "上", "开冲", "干", "走起", "出发", "搞起", "冲鸭",
                  "冲就完了", "开干", "马上", "这就去", "行动", "go"]),
    dict(id="wen", text="稳了", sub="STEADY", face="cool", prop="check",
         emotion="自信", intent="确认", series="日常", tags=["稳", "稳了", "靠谱", "拿捏"],
         caption="一切尽在掌握的“稳了”卡。",
         aliases=["稳", "稳了", "稳如老狗", "靠谱", "拿捏", "小意思", "包在我身上", "没问题",
                  "放心", "妥了", "稳稳的", "手拿把掐", "安排明白", "没问题"]),
    dict(id="bieji", text="别急", sub="TAKE IT EASY", face="calm", prop="sparkle",
         emotion="平静", intent="安抚", series="日常", tags=["别急", "慢慢来", "淡定", "别慌"],
         caption="让人冷静的“别急”卡。",
         aliases=["别急", "不要急", "慢慢来", "稳住", "淡定", "冷静", "别慌", "稍等", "等着",
                  "莫慌", "不急不急", "慢慢说", "放轻松", "take it easy", "别着急"]),
    dict(id="haojiahuo", text="好家伙", sub="OH WOW", face="surprised", prop="exclamation",
         emotion="惊讶", intent="感叹", series="情绪", tags=["好家伙", "我去", "哇", "没想到"],
         caption="被惊到的好家伙卡。",
         aliases=["好家伙", "好家伙我直接好家伙", "我去", "卧槽", "哇", "惊人", "没想到", "竟然",
                  "厉害了", "我的天", "天哪", "不会吧", "厉害了呀", "哇塞", "oh my god"]),
    dict(id="wandan", text="完蛋", sub="I'M DONE FOR", face="dead", prop="sweat",
         emotion="崩溃", intent="自嘲", series="情绪", tags=["完蛋", "完了", "凉了", "翻车"],
         caption="大事不妙的完蛋卡。",
         aliases=["完蛋", "完了", "芭比q了", "凉了", "寄了", "翻车", "出事", "糟了", "坏了",
                  "gg", "完犊子", "药丸", "没救了", "大事不好", "完蛋了"]),
    dict(id="keewu", text="可恶", sub="DAMN IT", face="angry", prop="lightning",
         emotion="生气", intent="吐槽", series="情绪", tags=["可恶", "生气", "气死", "讨厌"],
         caption="气鼓鼓的可恶卡。",
         aliases=["可恶", "气死我了", "生气", "愤怒", "恼火", "讨厌", "烦", "火大", "恨",
                  "咬牙", "气死", "太气人了", "可恶啊", "哼", "气鼓鼓"]),
    dict(id="haixiu", text="害羞", sub="SHY", face="shy", prop="heart",
         emotion="害羞", intent="回应", series="情绪", tags=["害羞", "脸红", "不好意思", "社恐"],
         caption="脸红红的害羞卡。",
         aliases=["害羞", "不好意思", "脸红", "羞羞", "社恐", "尴尬", "捂脸", "羞涩", "害羞了",
                  "别夸了", "怪不好意思", "脸红了", "羞死"]),
    dict(id="qinqin", text="亲亲", sub="KISS", face="kiss", prop="heart",
         emotion="亲昵", intent="表达爱意", series="日常", tags=["亲亲", "么么哒", "爱你", "比心"],
         caption="送上亲亲的爱心卡。",
         aliases=["亲亲", "么么哒", "亲一口", "爱你", "比心", "爱心", "love", "喜欢", "贴贴",
                  "木马", "亲亲你", "爱你哟", "mua", "比心心", "么么"]),
    dict(id="guzhang", text="鼓掌", sub="APPLAUSE", face="happy", prop="sparkle",
         emotion="欣赏", intent="夸赞", series="日常", tags=["鼓掌", "掌声", "精彩", "太棒了"],
         caption="啪啪鼓掌的欣赏卡。",
         aliases=["鼓掌", "掌声", "啪啪啪", "好精彩", "太棒了", "表演得好", "喝彩", "666",
                  "好活", "精彩", "厉害厉害", "再来一个", "鼓掌鼓掌", "拍手"]),
    dict(id="wenhao", text="问号", sub="WHAT?", face="confused", prop="question",
         emotion="疑惑", intent="提问", series="情绪", tags=["问号", "什么", "为啥", "真的假的"],
         caption="满头问号的疑惑卡。",
         aliases=["问号", "什么", "啥", "啊", "嗯", "疑问", "迷惑", "为啥", "怎么会", "真的假的",
                  "what", "为什么", "啥情况", "问号脸", "不懂就问"]),
    dict(id="tailate", text="太晚了", sub="SO LATE", face="sleepy", prop="moon",
         emotion="困倦", intent="催睡", series="日常", tags=["太晚了", "该睡了", "熬夜", "凌晨"],
         caption="提醒对方该睡了的深夜卡。",
         aliases=["太晚了", "时间不早了", "该睡了", "熬夜", "半夜了", "凌晨了", "睡了睡了",
                  "好晚了", "夜深了", "快睡吧", "别熬了", "晚安晚安"]),
    dict(id="shangban", text="上班", sub="WORK TIME", face="deadpan", prop="check",
         emotion="无奈", intent="打卡", series="职场", tags=["上班", "打工", "开工", "早八"],
         caption="打工人上班打卡卡。",
         aliases=["上班", "上班了", "打工", "开工", "到公司了", "又要上班", "早八", "通勤",
                  "打卡", "上工", "搬砖", "上班啦", "不想上班", "工作日"]),
    dict(id="laoban", text="老板好", sub="HELLO BOSS", face="cool", prop="star",
         emotion="礼貌", intent="问候", series="职场", tags=["老板好", "领导好", "汇报", "职场"],
         caption="见老板打招呼的职场卡。",
         aliases=["老板好", "领导好", "老板", "领导", "汇报", "收到老板", "老板早", "老大好",
                  "老板来了", "领导好呀", "给老板请安", "老板辛苦了"]),
    dict(id="xiexielaoban", text="谢谢老板", sub="THANKS BOSS", face="star", prop="heart",
         emotion="感谢", intent="感谢", series="职场", tags=["谢谢老板", "老板大气", "感谢", "红包"],
         caption="谢谢老板发红包的开心卡。",
         aliases=["谢谢老板", "老板大气", "谢谢金主", "感谢老板", "老板发财", "红包拿来", "老板真好",
                  "谢谢老板红包", "老板破费", "谢谢大佬", "感谢金主", "老板威武"]),
]


def load_font(path: Path, size: int) -> ImageFont.FreeTypeFont:
    for candidate in (path, FONT_BOLD, FONT_FALLBACK):
        if candidate and candidate.exists():
            try:
                return ImageFont.truetype(str(candidate), size=size)
            except OSError:
                continue
    return ImageFont.load_default()


def hex_color(value: str) -> tuple[int, int, int]:
    value = value.lstrip("#")
    return tuple(int(value[i:i + 2], 16) for i in (0, 2, 4))


def gradient(top: str, bottom: str) -> Image.Image:
    c1 = hex_color(top)
    c2 = hex_color(bottom)
    small = Image.new("RGB", (2, 64))
    px = small.load()
    for y in range(64):
        t = y / 63.0
        # 稍微偏中间的柔和渐变
        t = t * t * (3 - 2 * t)
        color = tuple(round(c1[i] + (c2[i] - c1[i]) * t) for i in range(3))
        for x in range(2):
            px[x, y] = color
    return small.resize((SIZE, SIZE), Image.Resampling.BICUBIC)


def rounded_mask() -> Image.Image:
    mask = Image.new("L", (SIZE, SIZE), 0)
    ImageDraw.Draw(mask).rounded_rectangle((0, 0, SIZE - 1, SIZE - 1), radius=CORNER, fill=255)
    return mask


def draw_star(draw: ImageDraw.ImageDraw, cx: float, cy: float, r: float, fill: str):
    points = []
    for i in range(10):
        angle = -math.pi / 2 + i * math.pi / 5
        radius = r if i % 2 == 0 else r * 0.42
        points.append((cx + math.cos(angle) * radius, cy + math.sin(angle) * radius))
    draw.polygon(points, fill=fill)


def draw_heart(draw: ImageDraw.ImageDraw, cx: float, cy: float, size: float, fill: str):
    # 两个圆 + 一个三角形，简单可靠
    r = size * 0.30
    draw.ellipse((cx - size * 0.5, cy - size * 0.32, cx - size * 0.5 + 2 * r, cy - size * 0.32 + 2 * r), fill=fill)
    draw.ellipse((cx + size * 0.5 - 2 * r, cy - size * 0.32, cx + size * 0.5, cy - size * 0.32 + 2 * r), fill=fill)
    draw.polygon([(cx - size * 0.48, cy - size * 0.05), (cx + size * 0.48, cy - size * 0.05),
                  (cx, cy + size * 0.58)], fill=fill)


def draw_face(draw: ImageDraw.ImageDraw, face: str, cx: int, cy: int, radius: int):
    ink = (42, 42, 54, 255)
    cream = (255, 248, 231, 255)
    blush = (255, 150, 160, 180)
    # 脸
    draw.ellipse((cx - radius, cy - radius, cx + radius, cy + radius), fill=cream)
    r = radius
    eye_dx = int(r * 0.38)
    eye_y = cy - int(r * 0.18)
    eye_r = max(5, int(r * 0.075))
    mouth_y = cy + int(r * 0.28)
    if face in ("laugh", "hug", "star", "happy"):
        # 弯弯的笑眼
        for dx in (-eye_dx, eye_dx):
            draw.arc((cx + dx - eye_r * 2, eye_y - eye_r, cx + dx + eye_r * 2, eye_y + eye_r),
                     start=200, end=340, fill=ink, width=max(4, int(r * 0.055)))
        if face == "laugh":
            draw.ellipse((cx - int(r * 0.24), mouth_y - int(r * 0.10), cx + int(r * 0.24), mouth_y + int(r * 0.22)),
                         fill=ink)
            draw.ellipse((cx - int(r * 0.11), mouth_y + int(r * 0.08), cx + int(r * 0.11), mouth_y + int(r * 0.19)),
                         fill=(255, 120, 140, 255))
        else:
            draw.arc((cx - int(r * 0.22), mouth_y - int(r * 0.12), cx + int(r * 0.22), mouth_y + int(r * 0.18)),
                     start=20, end=160, fill=ink, width=max(4, int(r * 0.05)))
    elif face == "deadpan":
        for dx in (-eye_dx, eye_dx):
            draw.ellipse((cx + dx - eye_r, eye_y - eye_r, cx + dx + eye_r, eye_y + eye_r), fill=ink)
        draw.line((cx - int(r * 0.16), mouth_y, cx + int(r * 0.16), mouth_y), fill=ink, width=max(4, int(r * 0.05)))
    elif face == "sad":
        for dx in (-eye_dx, eye_dx):
            draw.ellipse((cx + dx - eye_r, eye_y - eye_r, cx + dx + eye_r, eye_y + eye_r), fill=ink)
            draw.line((cx + dx - eye_r * 2, eye_y - eye_r * 3.2, cx + dx + eye_r * 2, eye_y - eye_r * 2.2),
                      fill=ink, width=max(3, int(r * 0.045)))
        draw.arc((cx - int(r * 0.22), mouth_y - int(r * 0.02), cx + int(r * 0.22), mouth_y + int(r * 0.28)),
                 start=200, end=340, fill=ink, width=max(4, int(r * 0.05)))
    elif face == "angry":
        for dx in (-eye_dx, eye_dx):
            draw.ellipse((cx + dx - eye_r, eye_y - eye_r, cx + dx + eye_r, eye_y + eye_r), fill=ink)
        draw.line((cx - eye_dx - eye_r * 2, eye_y - eye_r * 2.4, cx - eye_dx + eye_r * 2, eye_y - eye_r * 1.4),
                  fill=ink, width=max(4, int(r * 0.055)))
        draw.line((cx + eye_dx - eye_r * 2, eye_y - eye_r * 1.4, cx + eye_dx + eye_r * 2, eye_y - eye_r * 2.4),
                  fill=ink, width=max(4, int(r * 0.055)))
        draw.arc((cx - int(r * 0.22), mouth_y, cx + int(r * 0.22), mouth_y + int(r * 0.30)),
                 start=200, end=340, fill=ink, width=max(4, int(r * 0.05)))
    elif face == "surprised":
        for dx in (-eye_dx, eye_dx):
            draw.ellipse((cx + dx - eye_r * 2.2, eye_y - eye_r * 2.2, cx + dx + eye_r * 2.2, eye_y + eye_r * 2.2),
                         fill=(255, 255, 255, 255), outline=ink, width=max(3, int(r * 0.04)))
            draw.ellipse((cx + dx - eye_r * 0.9, eye_y - eye_r * 0.9, cx + dx + eye_r * 0.9, eye_y + eye_r * 0.9),
                         fill=ink)
        draw.ellipse((cx - int(r * 0.12), mouth_y - int(r * 0.05), cx + int(r * 0.12), mouth_y + int(r * 0.20)),
                     fill=ink)
    elif face == "wink":
        draw.arc((cx - eye_dx - eye_r * 2, eye_y - eye_r, cx - eye_dx + eye_r * 2, eye_y + eye_r),
                 start=200, end=340, fill=ink, width=max(4, int(r * 0.055)))
        draw.ellipse((cx + eye_dx - eye_r, eye_y - eye_r, cx + eye_dx + eye_r, eye_y + eye_r), fill=ink)
        draw.arc((cx - int(r * 0.22), mouth_y - int(r * 0.12), cx + int(r * 0.22), mouth_y + int(r * 0.18)),
                 start=20, end=160, fill=ink, width=max(4, int(r * 0.05)))
    elif face == "cool":
        draw.rounded_rectangle((cx - int(r * 0.66), eye_y - int(r * 0.22), cx + int(r * 0.66), eye_y + int(r * 0.18)),
                               radius=int(r * 0.09), fill=(35, 35, 45, 255))
        draw.line((cx - int(r * 0.08), eye_y - int(r * 0.04), cx + int(r * 0.08), eye_y - int(r * 0.04)),
                  fill=(255, 255, 255, 120), width=max(2, int(r * 0.03)))
        draw.arc((cx - int(r * 0.22), mouth_y - int(r * 0.12), cx + int(r * 0.22), mouth_y + int(r * 0.18)),
                 start=20, end=160, fill=ink, width=max(4, int(r * 0.05)))
    elif face == "sleepy":
        for dx in (-eye_dx, eye_dx):
            draw.arc((cx + dx - eye_r * 2, eye_y - eye_r, cx + dx + eye_r * 2, eye_y + eye_r),
                     start=20, end=160, fill=ink, width=max(4, int(r * 0.055)))
        draw.ellipse((cx - int(r * 0.09), mouth_y - int(r * 0.03), cx + int(r * 0.09), mouth_y + int(r * 0.13)),
                     fill=ink)
    elif face == "love":
        for dx in (-eye_dx, eye_dx):
            draw_heart(draw, cx + dx, eye_y, r * 0.30, (240, 70, 110, 255))
        draw.arc((cx - int(r * 0.22), mouth_y - int(r * 0.12), cx + int(r * 0.22), mouth_y + int(r * 0.18)),
                 start=20, end=160, fill=ink, width=max(4, int(r * 0.05)))
    elif face == "confused":
        draw.ellipse((cx - eye_dx - eye_r, eye_y - eye_r, cx - eye_dx + eye_r, eye_y + eye_r), fill=ink)
        draw.ellipse((cx + eye_dx - eye_r, eye_y - eye_r, cx + eye_dx + eye_r, eye_y + eye_r), fill=ink)
        draw.line((cx - eye_dx - eye_r * 2, eye_y - eye_r * 3.0, cx - eye_dx + eye_r * 2, eye_y - eye_r * 2.6),
                  fill=ink, width=max(3, int(r * 0.045)))
        # 波浪嘴
        points = []
        for i in range(9):
            x = cx - int(r * 0.22) + i * int(r * 0.055)
            y = mouth_y + int(math.sin(i * 1.7) * r * 0.03)
            points.append((x, y))
        draw.line(points, fill=ink, width=max(4, int(r * 0.05)), joint="curve")
    elif face == "smug":
        for dx in (-eye_dx, eye_dx):
            draw.arc((cx + dx - eye_r * 2, eye_y - eye_r, cx + dx + eye_r * 2, eye_y + eye_r),
                     start=200, end=340, fill=ink, width=max(4, int(r * 0.055)))
            draw.line((cx + dx - eye_r * 2, eye_y + eye_r, cx + dx + eye_r * 2, eye_y + eye_r),
                      fill=ink, width=max(3, int(r * 0.035)))
        draw.arc((cx - int(r * 0.18), mouth_y - int(r * 0.20), cx + int(r * 0.26), mouth_y + int(r * 0.10)),
                 start=15, end=145, fill=ink, width=max(4, int(r * 0.05)))
    elif face == "cry":
        for dx in (-eye_dx, eye_dx):
            draw.arc((cx + dx - eye_r * 2, eye_y - eye_r, cx + dx + eye_r * 2, eye_y + eye_r),
                     start=20, end=160, fill=ink, width=max(4, int(r * 0.055)))
        draw.ellipse((cx - int(r * 0.16), mouth_y - int(r * 0.02), cx + int(r * 0.16), mouth_y + int(r * 0.22)),
                     fill=ink)
        # 两条眼泪
        for dx in (-eye_dx, eye_dx):
            draw.ellipse((cx + dx - eye_r, eye_y + eye_r * 2, cx + dx + eye_r, eye_y + eye_r * 4.6),
                         fill=(120, 200, 255, 230))
    elif face == "determined":
        for dx in (-eye_dx, eye_dx):
            draw.ellipse((cx + dx - eye_r, eye_y - eye_r, cx + dx + eye_r, eye_y + eye_r), fill=ink)
        draw.line((cx - eye_dx - eye_r * 2, eye_y - eye_r * 2.6, cx - eye_dx + eye_r * 2, eye_y - eye_r * 1.8),
                  fill=ink, width=max(4, int(r * 0.055)))
        draw.line((cx + eye_dx - eye_r * 2, eye_y - eye_r * 1.8, cx + eye_dx + eye_r * 2, eye_y - eye_r * 2.6),
                  fill=ink, width=max(4, int(r * 0.055)))
        draw.arc((cx - int(r * 0.20), mouth_y - int(r * 0.06), cx + int(r * 0.20), mouth_y + int(r * 0.20)),
                 start=15, end=165, fill=ink, width=max(4, int(r * 0.05)))
    elif face == "shy":
        for dx in (-eye_dx, eye_dx):
            draw.arc((cx + dx - eye_r * 2, eye_y - eye_r, cx + dx + eye_r * 2, eye_y + eye_r),
                     start=200, end=340, fill=ink, width=max(4, int(r * 0.055)))
        draw.ellipse((cx - int(r * 0.62), eye_y + int(r * 0.12), cx - int(r * 0.34), eye_y + int(r * 0.32)), fill=blush)
        draw.ellipse((cx + int(r * 0.34), eye_y + int(r * 0.12), cx + int(r * 0.62), eye_y + int(r * 0.32)), fill=blush)
        draw.arc((cx - int(r * 0.14), mouth_y - int(r * 0.02), cx + int(r * 0.14), mouth_y + int(r * 0.14)),
                 start=20, end=160, fill=ink, width=max(4, int(r * 0.045)))
    elif face == "kiss":
        for dx in (-eye_dx, eye_dx):
            draw_heart(draw, cx + dx, eye_y, r * 0.26, (240, 70, 110, 255))
        draw.ellipse((cx - int(r * 0.08), mouth_y - int(r * 0.02), cx + int(r * 0.08), mouth_y + int(r * 0.12)),
                     fill=(230, 80, 110, 255))
    elif face == "dead":
        for dx in (-eye_dx, eye_dx):
            draw.line((cx + dx - eye_r * 1.5, eye_y - eye_r * 1.5, cx + dx + eye_r * 1.5, eye_y + eye_r * 1.5),
                      fill=ink, width=max(4, int(r * 0.055)))
            draw.line((cx + dx - eye_r * 1.5, eye_y + eye_r * 1.5, cx + dx + eye_r * 1.5, eye_y - eye_r * 1.5),
                      fill=ink, width=max(4, int(r * 0.055)))
        draw.ellipse((cx - int(r * 0.18), mouth_y - int(r * 0.02), cx + int(r * 0.18), mouth_y + int(r * 0.22)),
                     fill=ink)
    elif face == "tired":
        for dx in (-eye_dx, eye_dx):
            draw.arc((cx + dx - eye_r * 2, eye_y - eye_r, cx + dx + eye_r * 2, eye_y + eye_r),
                     start=20, end=160, fill=ink, width=max(4, int(r * 0.055)))
            draw.arc((cx + dx - eye_r * 2, eye_y + eye_r * 0.5, cx + dx + eye_r * 2, eye_y + eye_r * 2.2),
                     start=380, end=520, fill=(120, 120, 140, 120), width=max(2, int(r * 0.03)))
        draw.line((cx - int(r * 0.16), mouth_y, cx + int(r * 0.16), mouth_y), fill=ink, width=max(4, int(r * 0.05)))
    elif face == "calm":
        for dx in (-eye_dx, eye_dx):
            draw.arc((cx + dx - eye_r * 2, eye_y - eye_r, cx + dx + eye_r * 2, eye_y + eye_r),
                     start=200, end=340, fill=ink, width=max(4, int(r * 0.055)))
        draw.arc((cx - int(r * 0.18), mouth_y - int(r * 0.08), cx + int(r * 0.18), mouth_y + int(r * 0.16)),
                 start=20, end=160, fill=ink, width=max(4, int(r * 0.045)))
    elif face == "no":
        for dx in (-eye_dx, eye_dx):
            draw.line((cx + dx - eye_r * 1.4, eye_y - eye_r * 1.4, cx + dx + eye_r * 1.4, eye_y + eye_r * 1.4),
                      fill=ink, width=max(4, int(r * 0.055)))
            draw.line((cx + dx - eye_r * 1.4, eye_y + eye_r * 1.4, cx + dx + eye_r * 1.4, eye_y - eye_r * 1.4),
                      fill=ink, width=max(4, int(r * 0.055)))
        draw.line((cx - int(r * 0.18), mouth_y + int(r * 0.04), cx + int(r * 0.18), mouth_y + int(r * 0.04)),
                  fill=ink, width=max(4, int(r * 0.05)))
    elif face == "help":
        for dx in (-eye_dx, eye_dx):
            draw.ellipse((cx + dx - eye_r * 2.0, eye_y - eye_r * 2.0, cx + dx + eye_r * 2.0, eye_y + eye_r * 2.0),
                         fill=(255, 255, 255, 255), outline=ink, width=max(3, int(r * 0.04)))
            draw.ellipse((cx + dx - eye_r * 0.8, eye_y - eye_r * 0.8, cx + dx + eye_r * 0.8, eye_y + eye_r * 0.8),
                         fill=ink)
        draw.ellipse((cx - int(r * 0.14), mouth_y - int(r * 0.02), cx + int(r * 0.14), mouth_y + int(r * 0.24)),
                     fill=ink)
    else:
        for dx in (-eye_dx, eye_dx):
            draw.ellipse((cx + dx - eye_r, eye_y - eye_r, cx + dx + eye_r, eye_y + eye_r), fill=ink)
        draw.arc((cx - int(r * 0.18), mouth_y - int(r * 0.08), cx + int(r * 0.18), mouth_y + int(r * 0.16)),
                 start=20, end=160, fill=ink, width=max(4, int(r * 0.045)))


def draw_prop(draw: ImageDraw.ImageDraw, prop: str, cx: int, cy: int):
    white = (255, 255, 255, 235)
    accent = (255, 235, 160, 245)
    if prop == "heart":
        draw_heart(draw, cx, cy, 86, (255, 235, 240, 245))
    elif prop == "star":
        draw_star(draw, cx, cy, 48, (255, 246, 180, 250))
        draw_star(draw, cx - 64, cy + 36, 24, (255, 255, 255, 200))
    elif prop == "sparkle":
        draw_star(draw, cx, cy, 34, (255, 255, 255, 235))
        draw_star(draw, cx + 54, cy - 40, 18, (255, 255, 255, 180))
        draw_star(draw, cx - 58, cy + 34, 14, (255, 255, 255, 160))
    elif prop == "sweat":
        # 汗滴
        draw.ellipse((cx - 22, cy - 34, cx + 22, cy + 26), fill=(150, 220, 255, 230))
        draw.polygon([(cx - 16, cy - 14), (cx + 16, cy - 14), (cx, cy - 54)], fill=(150, 220, 255, 230))
    elif prop == "tear":
        draw.ellipse((cx - 18, cy - 28, cx + 18, cy + 22), fill=(150, 220, 255, 230))
        draw.polygon([(cx - 13, cy - 10), (cx + 13, cy - 10), (cx, cy - 48)], fill=(150, 220, 255, 230))
    elif prop == "z":
        for i, (dx, dy, size) in enumerate([(0, 0, 46), (40, -46, 32), (72, -82, 22)]):
            font = load_font(FONT_BOLD, size)
            draw.text((cx + dx, cy + dy), "Z", font=font, fill=white)
    elif prop == "moon":
        draw.ellipse((cx - 46, cy - 46, cx + 46, cy + 46), fill=(255, 245, 190, 245))
        draw.ellipse((cx - 26, cy - 54, cx + 60, cy + 32), fill=(0, 0, 0, 0))
    elif prop == "sun":
        draw.ellipse((cx - 40, cy - 40, cx + 40, cy + 40), fill=(255, 245, 170, 250))
        for i in range(8):
            angle = i * math.pi / 4
            x1 = cx + math.cos(angle) * 52
            y1 = cy + math.sin(angle) * 52
            x2 = cx + math.cos(angle) * 68
            y2 = cy + math.sin(angle) * 68
            draw.line((x1, y1, x2, y2), fill=(255, 245, 170, 230), width=6)
    elif prop == "lightning":
        draw.polygon([(cx + 10, cy - 60), (cx - 26, cy + 4), (cx - 2, cy + 4), (cx - 12, cy + 58),
                      (cx + 30, cy - 10), (cx + 4, cy - 10)], fill=(255, 246, 160, 250))
    elif prop == "question":
        font = load_font(FONT_BOLD, 92)
        draw.text((cx - 26, cy - 58), "?", font=font, fill=white)
    elif prop == "exclamation":
        font = load_font(FONT_BOLD, 100)
        draw.text((cx - 18, cy - 62), "!", font=font, fill=white)
    elif prop == "check":
        draw.line((cx - 38, cy + 2, cx - 10, cy + 32), fill=(255, 255, 255, 240), width=14)
        draw.line((cx - 10, cy + 32, cx + 44, cy - 34), fill=(255, 255, 255, 240), width=14)
    elif prop == "cross":
        draw.line((cx - 34, cy - 34, cx + 34, cy + 34), fill=(255, 235, 235, 245), width=14)
        draw.line((cx - 34, cy + 34, cx + 34, cy - 34), fill=(255, 235, 235, 245), width=14)
    elif prop == "confetti":
        colors = [(255, 255, 255, 230), (255, 235, 130, 240), (180, 240, 255, 230), (255, 180, 210, 230)]
        for i in range(12):
            x = cx + math.cos(i * 1.7) * (56 + (i % 3) * 14)
            y = cy + math.sin(i * 1.7) * (56 + (i % 4) * 12)
            draw.rounded_rectangle((x - 7, y - 4, x + 7, y + 4), radius=3, fill=colors[i % len(colors)])


def fit_font(text: str, max_width: int, start: int) -> ImageFont.FreeTypeFont:
    size = start
    while size >= 44:
        font = load_font(FONT_BOLD, size)
        bbox = font.getbbox(text)
        if bbox[2] - bbox[0] <= max_width:
            return font
        size -= 6
    return load_font(FONT_BOLD, 44)


def draw_text_centered(draw: ImageDraw.ImageDraw, text: str, y: int, font: ImageFont.FreeTypeFont, fill):
    bbox = font.getbbox(text)
    w = bbox[2] - bbox[0]
    h = bbox[3] - bbox[1]
    x = (SIZE - w) / 2 - bbox[0]
    # 阴影
    draw.text((x + 4, y + 6 + h * 0.0), text, font=font, fill=(0, 0, 0, 70))
    draw.text((x, y), text, font=font, fill=fill)
    return h


def render(sticker: dict, palette_index: int, index: int) -> str:
    top, bottom, accent = PALETTES[palette_index % len(PALETTES)]
    bg = gradient(top, bottom)
    canvas = Image.new("RGB", (SIZE, SIZE), (0, 0, 0))
    canvas.paste(bg, (0, 0))
    overlay = Image.new("RGBA", (SIZE, SIZE), (0, 0, 0, 0))
    draw = ImageDraw.Draw(overlay)

    # 轻装饰：大圆、小圆
    draw.ellipse((-90, -110, 210, 190), fill=(255, 255, 255, 26))
    draw.ellipse((330, 360, 600, 630), fill=(255, 255, 255, 22))
    draw.ellipse((360, 40, 460, 140), fill=(255, 255, 255, 24))

    # 点缀
    draw_prop(draw, sticker["prop"], 420, 104)

    # 脸
    draw_face(draw, sticker["face"], 256, 170, 96)

    # 主文案
    text = sticker["text"]
    font_size = 148 if len(text) <= 2 else (118 if len(text) == 3 else (98 if len(text) == 4 else 82))
    font = fit_font(text, 430, font_size)
    text_y = 286 if len(text) <= 2 else (292 if len(text) == 3 else (300 if len(text) == 4 else 308))
    draw_text_centered(draw, text, text_y, font, (255, 255, 255, 255))

    # 小字
    sub_font = load_font(FONT_REGULAR, 22)
    sub = sticker["sub"]
    bbox = sub_font.getbbox(sub)
    x = (SIZE - (bbox[2] - bbox[0])) / 2
    draw.text((x, 468), sub, font=sub_font, fill=(255, 255, 255, 190))

    # 高光
    highlight = Image.new("RGBA", (SIZE, SIZE), (0, 0, 0, 0))
    hd = ImageDraw.Draw(highlight)
    hd.ellipse((70, 60, 230, 140), fill=(255, 255, 255, 18))
    overlay = Image.alpha_composite(overlay, highlight)

    canvas = Image.alpha_composite(canvas.convert("RGBA"), overlay)
    canvas.putalpha(rounded_mask())
    filename = f"{index:02d}_{sticker['id']}.webp"
    path = IMAGE_DIR / filename
    canvas.save(path, "WEBP", quality=86, method=6)
    return filename


def main() -> int:
    if OUT.exists():
        # 只清理本脚本生成的内容，避免误删手工添加的文件
        for folder in (IMAGE_DIR,):
            if folder.exists():
                for child in folder.glob("*.webp"):
                    child.unlink()
    IMAGE_DIR.mkdir(parents=True, exist_ok=True)

    entries = []
    for i, sticker in enumerate(STICKERS, start=1):
        filename = render(sticker, i - 1, i)
        entries.append({
            "id": sticker["id"],
            "file": f"stickers/{filename}",
            "width": SIZE,
            "height": SIZE,
            "text": sticker["text"],
            "tags": sticker["tags"],
            "aliases": sticker["aliases"],
            "caption": sticker["caption"],
            "ocr": sticker["text"],
            "emotion": sticker["emotion"],
            "intent": sticker["intent"],
            "series": sticker["series"],
            "popularity": round(0.55 + (i % 5) * 0.06, 3),
            "license": "CC0-1.0",
            "source": "WDIME original, generated by tools/sticker/generate_core_pack.py",
        })

    index = {
        "schema": 1,
        "packId": "core",
        "name": "WDIME 日常表情包",
        "version": PACK_VERSION,
        "license": "CC0-1.0",
        "author": "WDIME",
        "description": "原创绘制的日常聊天反应表情包，可随安装包分发。",
        "stickers": entries,
    }
    (OUT / "index.json").write_text(json.dumps(index, ensure_ascii=False, indent=2), encoding="utf-8")
    (OUT / "version.txt").write_text(PACK_VERSION + "\n", encoding="utf-8")
    (OUT / "LICENSE.txt").write_text(
        "WDIME 日常表情包 (CC0-1.0)\n\n"
        "本表情包中的全部图片均由 tools/sticker/generate_core_pack.py 使用几何图形和系统字体\n"
        "现场绘制，不含影视截图、动漫角色、明星肖像或网络二创素材。\n\n"
        "在适用法律允许的范围内，作者放弃本作品的全部著作权及相关权利，\n"
        "将作品贡献至公有领域（CC0 1.0 Universal）。\n"
        "https://creativecommons.org/publicdomain/zero/1.0/\n",
        encoding="utf-8",
    )
    total = sum((IMAGE_DIR / e["file"].split("/")[-1]).stat().st_size for e in entries)
    print(f"generated {len(entries)} stickers, {total / 1024 / 1024:.2f} MB -> {OUT}")
    return 0


if __name__ == "__main__":
    sys.exit(main())

#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Kotlin 语法层面检查（没有 Kotlin 编译器、没有网络装不了时用）。

**重要局限，必须明确知道**：这个脚本只能查字符层面的问题——括号 / 引号 / 三引号字符串配对，以及同一个文件里
顶层声明（class/object/fun/val/var）重名。它不解析类型、不知道某个 API 是否存在、不知道参数类型对不对，
更不会做 Kotlin 编译器会做的「@Composable 函数只能在 @Composable 上下文里调用」这类检查。
也就是说：这个脚本全部通过，不代表 Kotlin 代码能编译。Kotlin 代码的编译结果只有 Gradle/Android Studio 能给出，
这里没有安装 Kotlin 编译器、也没有网络下载，所以没法替代它。

用法：python3 tools/kotlin_lint.py <目录>      退出码：有问题 = 1"""
import os, re, sys

def strip(s):
    """去掉注释、字符串、字符常量，括号/引号的配对关系保持不变（用占位字符代替内容，换行保留）"""
    out = []; i = 0; n = len(s)
    while i < n:
        c = s[i]
        if s.startswith("//", i):
            j = s.find("\n", i); j = n if j < 0 else j
            out.append(" " * (j - i)); i = j
        elif s.startswith("/*", i):
            j = s.find("*/", i + 2); j = n if j < 0 else j + 2
            out.append("".join(ch if ch == "\n" else " " for ch in s[i:j])); i = j
        elif s.startswith('"""', i):
            j = s.find('"""', i + 3); j = n if j < 0 else j + 3
            out.append('"""' + "".join(ch if ch == "\n" else " " for ch in s[i + 3:max(i + 3, j - 3)]) + ('"""' if j < n else "")); i = j
        elif c == '"':
            j = i + 1
            while j < n and s[j] != '"':
                j += 2 if s[j] == "\\" else 1
            j = min(n, j + 1)
            out.append('"' + " " * max(0, j - i - 2) + ('"' if j > i + 1 else "")); i = j
        elif c == "'":
            j = i + 1
            while j < n and s[j] != "'":
                j += 2 if s[j] == "\\" else 1
            j = min(n, j + 1)
            out.append("'" + " " * max(0, j - i - 2) + ("'" if j > i + 1 else "")); i = j
        else:
            out.append(c); i += 1
    return "".join(out)

def check_balance(name, s):
    probs = []
    stack = []
    pairs = {"(": ")", "{": "}", "[": "]"}
    close = set(pairs.values())
    for i, c in enumerate(s):
        if c in pairs:
            stack.append((c, i))
        elif c in close:
            if not stack:
                probs.append("%s:%d: 多了一个 %r，前面没有对应的左括号" % (name, s.count("\n", 0, i) + 1, c))
                continue
            o, oi = stack.pop()
            if pairs[o] != c:
                probs.append("%s:%d: %r 和它对应的 %r（第 %d 行）不匹配" % (name, s.count("\n", 0, i) + 1, c, o, s.count("\n", 0, oi) + 1))
    for o, oi in stack:
        probs.append("%s:%d: %r 没有对应的收尾" % (name, s.count("\n", 0, oi) + 1, o))
    if s.count('"') % 2 != 0:
        probs.append("%s: 双引号数量是奇数，可能有一个字符串没闭合" % name)
    return probs

TOP_DECL = re.compile(r"^(?:@\w+(?:\([^\n]*\))?\s*\n\s*)*(?:public |private |internal |protected |open |final |abstract |sealed |data |inline |value |fun interface |)*\s*(class|object|interface|fun|val|var)\s+(\w+)", re.M)

def check_dupes(name, s):
    probs = []
    seen = {}
    for m in TOP_DECL.finditer(s):
        kind, ident = m.group(1), m.group(2)
        # 只看顶层：declaration 关键字（class/fun/val/var 等）本身所在那一行，开头是不是紧贴左边（没有缩进）。
        # 注意 m.start() 是整个匹配（可能含前面的注解行）的起点，所以要用「关键字分组」m.start(1) 所在的那一行，
        # 不能用 m.start()——否则前面那段可选的注解/换行会把这一行算错，导致函数体内的局部变量被误判成顶层。
        kw_start = m.start(1)
        line_start = s.rfind("\n", 0, kw_start) + 1
        indent = kw_start - line_start
        if indent > 0: continue
        key = (kind, ident)
        if key in seen:
            probs.append("%s: 顶层 %s %s 声明了不止一次（第 %d 行和第 %d 行）" % (name, kind, ident, seen[key], s.count("\n", 0, m.start()) + 1))
        else:
            seen[key] = s.count("\n", 0, m.start()) + 1
    return probs

def main(root):
    probs = []
    n = 0
    for dp, _, fs in os.walk(root):
        for f in fs:
            if not f.endswith(".kt"): continue
            n += 1
            p = os.path.join(dp, f)
            raw = open(p, encoding="utf-8").read()
            s = strip(raw)
            probs += check_balance(f, s)
            probs += check_dupes(f, s)
    if probs:
        for p in probs: print("✗ " + p)
        print("Kotlin 语法检查：%d 个文件，%d 个问题（只查括号/引号/重名，不代表能编译——见本脚本文件头的说明）" % (n, len(probs)))
        return 1
    print("Kotlin 语法检查：%d 个文件，括号/引号/重名没有问题（只是语法层面；不代表能编译，这里没有 Kotlin 编译器也没有网络，没法真正验证）" % n)
    return 0

if __name__ == "__main__":
    sys.exit(main(sys.argv[1]))

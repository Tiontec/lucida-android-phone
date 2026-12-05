#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Java 参数个数检查（没有 android.jar 时用，补 java_refs.py 查不到的一类错误）：
 java_refs.py 只查「成员存在不存在」；这个脚本查「参数个数对不对」，范围是对**项目自己的类**的
   1. 静态调用   类名.方法(参数…)
   2. 构造调用   new 类名(参数…)
 某个方法名在该类里声明过，但没有任何一个重载接受这么多参数 → 报告。
 已知的盲区：通过变量的调用（x.foo(1, 2)）、同一个类里不带前缀的调用、参数类型对不对。这些要靠真正的编译。
用法：python3 tools/java_arity.py <java 源码目录>      退出码：有问题 = 1"""
import os, re, sys

def strip(s):
    s = re.sub(r'"(?:\\.|[^"\\\n])*"', '""', s)
    s = re.sub(r"'(?:\\.|[^'\\\n])'", "''", s)
    s = re.sub(r'//[^\n]*', '', s)
    s = re.sub(r'/\*.*?\*/', lambda m: '\n' * m.group(0).count('\n'), s, flags=re.S)
    return s

def split_args(text):
    """按最外层的逗号切开；括号 () [] {} 和泛型 <...> 里面的逗号不算"""
    parts, depth, ang, cur = [], 0, 0, []
    prev = ''
    for i, ch in enumerate(text):
        if ch in '([{': depth += 1
        elif ch in ')]}': depth -= 1
        elif ch == '<' and prev and (prev.isalnum() or prev == '_') and i + 1 < len(text) and (text[i + 1].isupper() or text[i + 1] in '?>'): ang += 1
        elif ch == '>' and ang > 0 and prev != '-': ang -= 1
        if ch == ',' and depth == 0 and ang == 0:
            parts.append(''.join(cur)); cur = []
        else:
            cur.append(ch)
        if not ch.isspace(): prev = ch
    last = ''.join(cur)
    if last.strip() or parts: parts.append(last)
    return [p for p in parts] if any(p.strip() for p in parts) else []

def count_params(plist):
    plist = plist.strip()
    if not plist: return (0, False)
    ps = split_args(plist)
    var = any('...' in p for p in ps)
    return (len(ps), var)

def matching_paren(s, i):
    """s[i] == '('，返回对应 ')' 的下标"""
    d = 0
    for j in range(i, len(s)):
        if s[j] == '(': d += 1
        elif s[j] == ')':
            d -= 1
            if d == 0: return j
    return -1

root = sys.argv[1]
srcs = {}
for dp, dn, fn in os.walk(root):
    for f in fn:
        if f.endswith('.java'):
            srcs[f[:-5]] = strip(open(os.path.join(dp, f), encoding='utf-8').read())

METHOD_RE = re.compile(r'(?:^|[;{}\n])\s*(?:@\w+\s+)*(?:(?:public|private|protected|static|final|abstract|synchronized|native)\s+)*(?:<[^>]+>\s*)?[\w<>\[\],.? ]+?\s+(\w+)\s*\(([^()]*)\)\s*(?:throws\s+[\w., ]+)?\s*[{;]')
KEYWORDS = {'if', 'for', 'while', 'switch', 'catch', 'return', 'new', 'else', 'synchronized', 'try'}

decl = {}       # 类名 -> {方法名 -> [(个数, 变长)]}
ctors = {}      # 类名 -> [(个数, 变长)]
for cname, s in srcs.items():
    d = {}
    for m in METHOD_RE.finditer(s):
        name, pl = m.group(1), m.group(2)
        if name in KEYWORDS: continue
        d.setdefault(name, []).append(count_params(pl))
    decl[cname] = d
    cs = []
    for m in re.finditer(r'(?:^|[;{}\n])\s*(?:(?:public|private|protected)\s+)?' + re.escape(cname) + r'\s*\(([^()]*)\)\s*(?:throws\s+[\w., ]+)?\s*\{', s):
        cs.append(count_params(m.group(1)))
    ctors[cname] = cs

def ok(n, overloads):
    for k, var in overloads:
        if n == k or (var and n >= k - 1): return True
    return False

problems = []
checked = 0
for cname, s in srcs.items():
    line_of = lambda pos: s.count('\n', 0, pos) + 1
    # 1 静态调用  Cls.method(
    for m in re.finditer(r'(?<![\w.])([A-Z]\w*)\.(\w+)\s*\(', s):
        target, name = m.group(1), m.group(2)
        if target not in decl or name not in decl[target]: continue
        op = m.end() - 1; cp = matching_paren(s, op)
        if cp < 0: continue
        n = len(split_args(s[op + 1:cp]))
        checked += 1
        if not ok(n, decl[target][name]):
            want = sorted({k for k, _ in decl[target][name]})
            problems.append("%s.java:%d: %s.%s(…) 传了 %d 个参数，%s 里这个方法只有 %s 个参数的写法" % (cname, line_of(m.start()), target, name, n, target, '/'.join(map(str, want))))
    # 2 构造调用  new Cls(
    for m in re.finditer(r'\bnew\s+([A-Z]\w*)\s*(?:<[^>()]*>)?\s*\(', s):
        target = m.group(1)
        if target not in decl: continue
        op = m.end() - 1; cp = matching_paren(s, op)
        if cp < 0: continue
        n = len(split_args(s[op + 1:cp]))
        checked += 1
        cs = ctors.get(target, [])
        if not cs: cs = [(0, False)]          # 没写构造函数 = 只有默认的无参构造
        # 内部类 / 匿名类（后面紧跟 {）也走同一套构造规则
        if not ok(n, cs):
            want = sorted({k for k, _ in cs})
            problems.append("%s.java:%d: new %s(…) 传了 %d 个参数，%s 的构造函数只有 %s 个参数的写法" % (cname, line_of(m.start()), target, n, target, '/'.join(map(str, want))))

if problems:
    for p in problems: print("✗ " + p)
    print("参数个数检查：%d 个文件，检查了 %d 处调用，%d 个可疑" % (len(srcs), checked, len(problems)))
    sys.exit(1)
print("参数个数检查：%d 个文件，检查了 %d 处调用，0 个可疑" % (len(srcs), checked))

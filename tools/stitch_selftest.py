#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""拼接引擎自测（需要 JDK）：把 PanoStitcher.java 和 tools/stitch_test/ 下的两个测试一起编译并运行。
  ST   ：用解析出来的「真实世界」渲染一组模拟照片（含曝光差、完整球面、半圈、视角估计偏差），拼接后与真实世界比误差；
  E2E  ：按手机真实的姿态约定（东-北-天）渲染照片，再用拍摄页里同样的公式换算姿态、对齐起点、拼接，核对没有镜像 / 反向 / 起点没对齐。
用法：python3 tools/stitch_selftest.py        退出码：失败 = 1；没有 JDK = 0（跳过）。"""
import os, shutil, subprocess, sys, tempfile
ROOT = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
SRC = os.path.join(ROOT, "app", "src", "main", "java", "com", "lucida", "camera", "PanoStitcher.java")
TESTS = os.path.join(ROOT, "tools", "stitch_test")

def javac_cmd():
    j = shutil.which("javac")
    if j: return [j]
    java = shutil.which("java")
    if java:
        r = subprocess.run([java, "--list-modules"], stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, universal_newlines=True)
        if "jdk.compiler" in (r.stdout or ""): return [java, "-m", "jdk.compiler/com.sun.tools.javac.Main"]
    return None

def main():
    jc = javac_cmd()
    if not jc:
        print("没有 JDK，跳过拼接引擎自测"); return 0
    tmp = tempfile.mkdtemp(prefix="stitchtest")
    try:
        pkg = os.path.join(tmp, "src", "com", "lucida", "camera"); os.makedirs(pkg)
        shutil.copy(SRC, pkg)
        for f in os.listdir(TESTS):
            if f.endswith(".java"): shutil.copy(os.path.join(TESTS, f), pkg)
        out = os.path.join(tmp, "out"); os.makedirs(out)
        files = [os.path.join(pkg, f) for f in os.listdir(pkg)]
        r = subprocess.run(jc + ["-nowarn", "-encoding", "UTF-8", "-d", out] + files, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, universal_newlines=True)
        if r.returncode != 0:
            print("编译失败："); print("\n".join(l for l in r.stdout.splitlines() if "JAVA_TOOL" not in l)); return 1
        java = shutil.which("java") or "java"
        for cls in ("ST", "E2E"):
            r = subprocess.run([java, "-Dfile.encoding=UTF-8", "-Dstdout.encoding=UTF-8", "-Xmx1g", "-cp", out, "com.lucida.camera." + cls],
                               stdout=subprocess.PIPE, stderr=subprocess.STDOUT, universal_newlines=True)
            lines = [l for l in r.stdout.splitlines() if "JAVA_TOOL" not in l]
            print("\n".join(lines))
            if r.returncode != 0: print(cls + " 失败"); return 1
        print("拼接引擎自测全部通过")
        return 0
    finally:
        shutil.rmtree(tmp, ignore_errors=True)

if __name__ == "__main__":
    sys.exit(main())

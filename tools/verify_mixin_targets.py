#!/usr/bin/env python3
"""Static verification of UniLogin Fabric mixin targets against a Minecraft jar.

Mixin `@Inject(method = "...")` and `@Shadow` declarations are strings / fields that javac
does not type-check against the game jar; a wrong name only fails when the target class loads.
This developer tool parses the mixin sources and checks every injection method exists in the
26.4.1 jar with a matching parameter list, and every @Shadow member exists.

Usage (from the branch root):
    python tools/verify_mixin_targets.py [path/to/minecraft-client.jar]
If no jar is given, the Fabric Loom cache for 26.4.1 is used.
"""
import os
import re
import subprocess
import sys
import glob

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
MIXIN_DIRS = [
    os.path.join(ROOT, "src", "main", "java", "io", "github", "codfish789", "unilogin", "neoforge", "mixin"),
    os.path.join(ROOT, "src", "main", "java", "io", "github", "codfish789", "unilogin", "neoforge", "client", "mixin"),
]
JAVAP = os.path.join(os.environ["JAVA_HOME"], "bin", "javap.exe" if os.name == "nt" else "javap") if os.environ.get("JAVA_HOME") else "javap"


def default_jar():
    base = os.path.join(os.path.expanduser("~"), ".gradle", "caches", "fabric-loom", "26.4.1")
    for name in ("minecraft-client.jar", "minecraft-merged.jar"):
        p = os.path.join(base, name)
        if os.path.exists(p):
            return p
    raise SystemExit("cannot locate minecraft jar; pass it as argv[1]")


def strip_generics(s):
    out = []
    depth = 0
    for c in s:
        if c == "<":
            depth += 1
        elif c == ">":
            depth -= 1
        elif depth == 0:
            out.append(c)
    return "".join(out)


def simple(type_name):
    t = strip_generics(type_name).strip()
    t = t.replace("...", "[]")
    t = t.replace("[]", "")
    parts = t.split(".")
    return parts[-1]


def javap_members(jar, fqcn):
    res = subprocess.run([JAVAP, "-p", "-classpath", jar, fqcn], capture_output=True, text=True)
    if res.returncode != 0:
        raise RuntimeError(res.stderr.strip())
    methods = []  # (name, [param simple names])
    fields = set()
    for line in res.stdout.splitlines():
        s = line.strip()
        if not s or s.startswith(("Compiled from", "public ", "class ", "interface ", "abstract ", "final ")) and "(" not in s:
            m = re.search(r"([\w$]+);$", s)
            if m and " " in s:
                fields.add(m.group(1))
            continue
        m = re.search(r"([\w$]+)\((.*)\);?$", s)
        if m and "(" in s:
            name, params = m.group(1), m.group(2)
            names = [simple(p) for p in params.split(",") if p.strip()]
            methods.append((name, names))
            continue
        m = re.search(r"([\w$]+);$", s)
        if m and "(" not in s and " " in s:
            fields.add(m.group(1))
    return methods, fields


def parse_imports(src):
    imp = {}
    for m in re.finditer(r"import\s+([\w.]+);", src):
        fq = m.group(1)
        imp[fq.split(".")[-1]] = fq
    return imp


def main():
    jar = sys.argv[1] if len(sys.argv) > 1 else default_jar()
    failures = 0
    checks = 0
    rows = []
    for d in MIXIN_DIRS:
        for path in sorted(glob.glob(os.path.join(d, "*.java"))):
            src = open(path, encoding="utf-8").read()
            imp = parse_imports(src)
            tm = re.search(r"@Mixin\(([\w.]+)\.class\)", src)
            if not tm:
                continue
            target = imp.get(tm.group(1), tm.group(1))
            methods, fields = javap_members(jar, target)
            # @Shadow fields
            for m in re.finditer(r"@Shadow\s+(?:public|protected|private)?\s*(?:final\s+)?([\w.<>,\s]+?)\s+(\w+)\s*;", src):
                checks += 1
                name = m.group(2)
                if name in fields:
                    rows.append(("OK  ", os.path.basename(path), "shadow field", name, "in " + tm.group(1)))
                else:
                    failures += 1
                    rows.append(("FAIL", os.path.basename(path), "shadow field", name, "NOT in " + tm.group(1)))
            # @Shadow methods
            for m in re.finditer(r"@Shadow\s+(?:public|protected|private)?\s*(?:abstract\s+)?([\w.<>]+)\s+(\w+)\s*\(([^)]*)\)\s*;", src):
                checks += 1
                name, params = m.group(2), m.group(3)
                want = [simple(p) for p in params.split(",") if p.strip()]
                ok = any(n == name and ps == want for n, ps in methods)
                rows.append(("OK  " if ok else "FAIL", os.path.basename(path), "shadow method", name + "(" + ",".join(want) + ")", "in " + tm.group(1)))
                if not ok:
                    failures += 1
            # @Inject methods
            for m in re.finditer(r'@Inject\(method\s*=\s*"([^"]+)".*?\)\s*\r?\n\s*private\s+void\s+([\w$]+)\(([^)]*)\)', src, re.S):
                checks += 1
                raw_method, handler, params = m.group(1), m.group(2), m.group(3)
                target_method = raw_method.split('(')[0]
                plist = [p.strip() for p in params.split(",") if p.strip()]
                # drop trailing CallbackInfo / CallbackInfoReturnable<...>
                if plist and "CallbackInfo" in plist[-1]:
                    plist = plist[:-1]
                want = [simple(p.split()[0]) for p in plist]
                cands = [ps for n, ps in methods if n == target_method]
                ok = any(ps == want for ps in cands)
                rows.append(("OK  " if ok else "FAIL", os.path.basename(path), "inject", target_method + "(" + ",".join(want) + ")",
                             "in " + tm.group(1) + ("" if ok else " candidates=" + str(cands))))
                if not ok:
                    failures += 1
    for r in rows:
        print("%s %-38s %-12s %-55s %s" % r)
    print("\n%d mixin target checks, %d failure(s), jar=%s" % (checks, failures, jar))
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main())

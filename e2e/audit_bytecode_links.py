#!/usr/bin/env python3
"""Audit remapped UniLogin 1.16.5 classes for net.minecraft method/field references that do not
exist in the intermediary runtime jar (client+server merged). Catches Yarn<->intermediary mapping
mismatches (e.g. Yarn 1.16.5+build.10's Formatting.byCode / Style.withUnderline / HungerManager
saturation IDs) before they become NoSuchMethodError in production."""
import re, subprocess, zipfile
from collections import defaultdict

OUR_JAR = r"D:\Project\UniLogin-worktrees\1.16.5-Fabric\build\libs\UniLogin-1.0.0-1.16.5-Fabric.jar"
RUNTIME = r"C:\Users\PC\.gradle\caches\fabric-loom\minecraftMaven\net\minecraft\minecraft-merged-intermediary\1.16.5-net.fabricmc.yarn.1_16_5.1.16.5+build.10-v2\minecraft-merged-intermediary-1.16.5-net.fabricmc.yarn.1_16_5.1.16.5+build.10-v2.jar"
JAVAP = r"C:\Program Files\Java\jdk-17.0.20.1\bin\javap.exe"

def javap(*args):
    return subprocess.run([JAVAP] + list(args), capture_output=True, text=True, errors="replace").stdout

def strip_generics(s):
    out = s
    while True:
        n = re.sub(r"<[^<>]*>", "", out)
        if n == out:
            return out
        out = n

def parse_header(line):
    """Return (fqcn, [super/interfaces]) for a javap class header line, else None."""
    s = strip_generics(line.strip())
    if not s.endswith("{"):
        return None
    toks = [t for chunk in s[:-1].split() for t in chunk.split(",") if t]
    kind_idx = None
    for i, t in enumerate(toks):
        if t in ("class", "interface", "enum"):
            kind_idx = i
            break
    if kind_idx is None or kind_idx + 1 >= len(toks):
        return None
    name = toks[kind_idx + 1]
    sups = []
    # take the LAST "extends" (generic bounds like <R extends X> may precede it)
    if "extends" in toks:
        j = len(toks) - 1 - toks[::-1].index("extends")
        j += 1
        while j < len(toks) and toks[j] != "implements":
            sups.append(toks[j])
            j += 1
    if "implements" in toks:
        j = toks.index("implements") + 1
        while j < len(toks):
            sups.append(toks[j])
            j += 1
    clean = []
    for x in sups:
        x = x.split("<")[0]
        if x.startswith("net.minecraft."):
            clean.append(x)
    return name, clean

with zipfile.ZipFile(OUR_JAR) as z:
    our_classes = [n[:-6].replace("/", ".") for n in z.namelist()
                   if n.endswith(".class") and n.startswith("io/github/codfish789/")]

method_refs = defaultdict(set)
field_refs = defaultdict(set)
for cls in our_classes:
    out = javap("-p", "-c", "-cp", OUR_JAR, cls)
    for ln in out.splitlines():
        m = re.search(r"// (?:Interface)?Method (net/minecraft/[\w/$]+)\.([\w$<>]+):(\S+)", ln)
        if m:
            method_refs[m.group(1).replace("/", ".")].add((m.group(2), m.group(3), cls))
            continue
        m = re.search(r"// Field (net/minecraft/[\w/$]+)\.([\w$]+):(\S+)", ln)
        if m:
            field_refs[m.group(1).replace("/", ".")].add((m.group(2), m.group(3), cls))

supers = {}
def discover(names):
    pending = sorted(n for n in names if n not in supers)
    while pending:
        batch, pending = pending[:30], pending[30:]
        out = javap("-p", "-cp", RUNTIME, *batch)
        unresolved = set(batch)
        for ln in out.splitlines():
            h = parse_header(ln)
            if h:
                supers[h[0]] = h[1]
                unresolved.discard(h[0])
        for n in unresolved:
            supers[n] = []  # class not present
    newly = set()
    for n in names:
        for s in supers.get(n, []):
            if s.startswith("net.minecraft.") and s not in supers:
                newly.add(s)
    if newly:
        discover(sorted(newly))

discover(sorted(set(method_refs) | set(field_refs)))

runtime_methods = defaultdict(set)
runtime_fields = defaultdict(set)
resolved = set()
names = sorted(supers)
for i in range(0, len(names), 30):
    batch = names[i:i + 30]
    out = javap("-p", "-s", "-cp", RUNTIME, *batch)
    cur = None
    lines = out.splitlines()
    for j, ln in enumerate(lines):
        h = parse_header(ln)
        if h:
            cur = h[0]
            resolved.add(cur)
            continue
        if ln.startswith("Error: class not found"):
            continue
        if "descriptor: " in ln and j > 0:
            decl = lines[j - 1].strip()
            desc = ln.split("descriptor: ", 1)[1].strip()
            if not cur:
                continue
            if "(" in decl:
                m2 = re.search(r"([\w$<>]+)\(", decl)
                if m2:
                    runtime_methods[cur].add((m2.group(1), desc))
            else:
                m2 = re.search(r"([\w$]+);$", decl)
                if m2:
                    runtime_fields[cur].add((m2.group(1), desc))

def has_member(owner, name, desc, methods, seen=None):
    if seen is None:
        seen = set()
    if owner in seen:
        return False
    seen.add(owner)
    table = runtime_methods if methods else runtime_fields
    if (name, desc) in table.get(owner, set()):
        return True
    for s in supers.get(owner, []):
        if has_member(s, name, desc, methods, seen):
            return True
    return False

missing = {}
for owner, refs in method_refs.items():
    for name, desc, where in refs:
        if owner not in resolved or not has_member(owner, name, desc, True):
            missing.setdefault(("method", owner, name, desc), set()).add(where)
for owner, refs in field_refs.items():
    for name, desc, where in refs:
        if owner not in resolved or not has_member(owner, name, desc, False):
            missing.setdefault(("field", owner, name, desc), set()).add(where)

print("own classes:", len(our_classes), "| mc owners ref'd:", len(set(method_refs) | set(field_refs)), "| closure:", len(names), "| resolved:", len(resolved), "| unresolved:", sorted(set(names) - resolved)[:8])
print("missing runtime links:", len(missing))
for (kind, owner, name, desc), wh in sorted(missing.items()):
    print(f"  {kind} {owner}.{name}{desc}  <- {', '.join(sorted(wh))}")
if not missing:
    print("OK: all net.minecraft references resolve in the intermediary runtime jar.")

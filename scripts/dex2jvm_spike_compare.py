#!/usr/bin/env python3
import sys, zipfile, re, json, hashlib

ANDROID_PAT = re.compile(rb'android/|androidx/|dalvik/|android\.webkit|SharedPreferences|ContentResolver|getSystemService')

def classes(path):
    with zipfile.ZipFile(path) as z:
        return sorted([n for n in z.namelist() if n.endswith('.class')])

def scan_android_refs(path):
    hits=[]
    with zipfile.ZipFile(path) as z:
        for name in z.namelist():
            if not name.endswith('.class'): continue
            data=z.read(name)
            if ANDROID_PAT.search(data):
                # collect readable-ish tokens
                strings=set(re.findall(rb'[A-Za-z0-9_$/\.]{4,}', data))
                for s in strings:
                    ss=s.decode('utf-8','ignore')
                    if any(k in ss for k in ['android','androidx','dalvik','webkit','SharedPreferences','ContentResolver','getSystemService']):
                        hits.append((name, ss))
    # dedupe
    out={}
    for n,s in hits:
        out.setdefault(n,set()).add(s)
    return {k:sorted(v)[:20] for k,v in out.items()}

def sha256(path):
    return hashlib.sha256(open(path,'rb').read()).hexdigest()

def main():
    if len(sys.argv) < 3:
        print('usage: compare.py <companion.jar> <translated.jar> [cs3]'); sys.exit(2)
    comp, trans = sys.argv[1], sys.argv[2]
    cs3 = sys.argv[3] if len(sys.argv)>3 else None
    c=classes(comp); t=classes(trans)
    cs=set(c); ts=set(t)
    report={
        'companion': comp,
        'translated': trans,
        'companion_class_count': len(c),
        'translated_class_count': len(t),
        'missing_in_translated': sorted(cs-ts),
        'extra_in_translated': sorted(ts-cs),
        'companion_android_ref_hits': scan_android_refs(comp),
        'translated_android_ref_hits': scan_android_refs(trans),
    }
    if cs3:
        report['cs3']=cs3
        report['cs3_sha256']=sha256(cs3)
        with zipfile.ZipFile(cs3) as z:
            report['cs3_entries']=z.namelist()
    print(json.dumps(report, indent=2))
    # non-zero only on missing core classes
    missing=report['missing_in_translated']
    if missing:
        print('MISSING_CLASSES', missing, file=sys.stderr); sys.exit(1)

if __name__=='__main__':
    main()

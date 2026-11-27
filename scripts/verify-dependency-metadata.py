#!/usr/bin/env python3
"""Compare generated Gradle SHA-256 metadata against fresh upstream bytes.
No credentials, no trust-on-first-use approval. Fail if any artifact cannot be verified.
"""
import concurrent.futures as cf
import hashlib
import re
import sys
import urllib.request
import urllib.error
import urllib.parse
import xml.etree.ElementTree as ET

NS = {"g": "https://schema.gradle.org/dependency-verification"}
BASES = ("https://dl.google.com/dl/android/maven2/",
         "https://repo.maven.apache.org/maven2/",
         "https://plugins.gradle.org/m2/")
HOSTS = {"dl.google.com", "repo.maven.apache.org", "plugins.gradle.org",
         "plugins-artifacts.gradle.org", "repo1.maven.org", "maven.google.com"}
class SafeRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        u = urllib.parse.urlsplit(newurl)
        if u.scheme != "https" or u.hostname not in HOSTS or u.username or u.password or u.port not in (None,443):
            raise ValueError("Unapproved upstream redirect")
        return super().redirect_request(req, fp, code, msg, headers, newurl)

def verify(item):
    group, name, version, artifact, expected = item
    path = "/".join([group.replace(".","/"),name,version,artifact])
    bases = BASES if group.startswith(("com.android","androidx","com.google.testing.platform")) else (BASES[1],BASES[0],BASES[2])
    for base in bases:
        try:
            with urllib.request.build_opener(SafeRedirect()).open(base+path, timeout=45) as response:
                digest = hashlib.sha256()
                while True:
                    chunk = response.read(1024*1024)
                    if not chunk: break
                    digest.update(chunk)
            if digest.hexdigest() == expected:
                return True,path
            return False,path+" (checksum mismatch)"
        except (OSError, ValueError, urllib.error.URLError):
            continue
    return False,path+" (unavailable)"

def main():
    raw=open(sys.argv[1],"rb").read()
    root=ET.fromstring(raw)
    items=[]
    for c in root.findall("g:components/g:component",NS):
        group,name,version=(c.attrib[k] for k in ("group","name","version"))
        for a in c.findall("g:artifact",NS):
            hashes=a.findall("g:sha256",NS)
            assert len(hashes)==1 and re.fullmatch(r"[0-9a-f]{64}",hashes[0].attrib["value"])
            artifact=a.attrib["name"]
            assert all(re.fullmatch(r"[A-Za-z0-9_.+-]+",x) and x not in (".","..") for x in (group,name,version,artifact))
            items.append((group,name,version,artifact,hashes[0].attrib["value"]))
    assert items
    failures=[]
    with cf.ThreadPoolExecutor(max_workers=8) as pool:
        for ok,path in pool.map(verify,items):
            if not ok: failures.append(path)
    print("Metadata SHA-256:",hashlib.sha256(raw).hexdigest())
    print(f"Verified {len(items)-len(failures)}/{len(items)} artifact bytes")
    for path in failures: print("FAILED:",path)
    if failures: sys.exit(1)
    # Public metadata only; emit exact bytes in base64 for the maintainer connector.
    import base64
    print("VERIFIED_METADATA_BASE64_BEGIN")
    encoded=base64.b64encode(raw).decode("ascii")
    for i in range(0,len(encoded),2000): print(encoded[i:i+2000])
    print("VERIFIED_METADATA_BASE64_END")

if __name__=="__main__": main()

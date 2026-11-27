#!/usr/bin/env python3
"""Offline verification transport regressions (synthetic bytes, no network)."""
import hashlib
import importlib.util
import io
import pathlib
import unittest
from unittest.mock import patch

spec=importlib.util.spec_from_file_location("verify_metadata",pathlib.Path(__file__).with_name("verify-dependency-metadata.py"))
module=importlib.util.module_from_spec(spec)
spec.loader.exec_module(module)

class Response(io.BytesIO):
    def __init__(self,body,declared=None):
        super().__init__(body)
        self.headers={"Content-Length":str(len(body) if declared is None else declared)}

class Opener:
    def __init__(self,responses): self.responses=iter(responses); self.calls=0
    def open(self,req,timeout):
        self.calls+=1
        result=next(self.responses)
        if isinstance(result,Exception): raise result
        return result

class VerificationTest(unittest.TestCase):
    data=b"synthetic dependency"
    item=("org.example","fixture","1.0","fixture-1.0.jar",hashlib.sha256(data).hexdigest())
    def test_transport_retry_and_truncated_response(self):
        op=Opener([Response(self.data,999),OSError("network"),Response(self.data)])
        with patch.object(module.urllib.request,"build_opener",return_value=op):
            self.assertTrue(module.verify(self.item)[0])
        self.assertEqual(3,op.calls)
    def test_mismatch_fails_without_trying_another_origin(self):
        op=Opener([Response(b"different")])
        with patch.object(module.urllib.request,"build_opener",return_value=op):
            ok,reason=module.verify(self.item)
        self.assertFalse(ok)
        self.assertIn("checksum mismatch",reason)
        self.assertEqual(1,op.calls)
    def test_unavailable_artifact_fails_closed(self):
        op=Opener([OSError("unavailable")]*12)
        with patch.object(module.urllib.request,"build_opener",return_value=op),patch.object(module.time,"sleep"):
            ok,reason=module.verify(self.item)
        self.assertFalse(ok)
        self.assertIn("unavailable",reason)
        self.assertEqual(12,op.calls)

if __name__=="__main__": unittest.main()

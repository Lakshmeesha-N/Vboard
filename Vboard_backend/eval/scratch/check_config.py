"""One-off parity check: new app/core/config/ package vs .config_baseline.json.

Safe by design: only field NAMES and non-secret values are printed.
Run from Vboard_backend/:  .venv/Scripts/python.exe -I eval/scratch/check_config.py
Delete this file when done.
"""

import json
import re

import app.core.config as c

print("MODULE:", c.__file__)
s = c.Settings()
d = s.model_dump()
cred = re.compile(r"://[^/]*@")
safe = {
    k: v
    for k, v in sorted(d.items())
    if not any(t in k.upper() for t in ("KEY", "TOKEN", "SECRET", "PASSWORD"))
    and not (isinstance(v, str) and cred.search(v))
}
base = json.load(open(".config_baseline.json"))
print("NEW_FIELDS:", sorted(set(safe) - set(base)))
print("MISSING:", sorted(set(base) - set(safe)))
print("CHANGED:", {k: (base[k], safe[k]) for k in base if k in safe and base[k] != safe[k]})
print("SAME_IMPORT:", c.config is c.settings)

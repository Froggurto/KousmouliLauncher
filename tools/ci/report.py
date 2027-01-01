"""Writes the short version of what went wrong in a build: compile errors and failed tests, nothing else."""
import glob
import re
import sys
import xml.etree.ElementTree as ET

LOG, OUT = sys.argv[1], sys.argv[2]
ABOUT = sys.argv[3] if len(sys.argv) > 3 else ""
MOST = 25


def compile_errors(log):
    found = []
    for line in log.splitlines():
        if line.startswith("e: ") or re.search(r"(AAPT: )?error: ", line):
            short = re.sub(r"file://\S*?/app/src/", "app/src/", line.removeprefix("e: ")).strip()
            if short not in found:
                found.append(short)
    return found


def went_wrong(log):
    """Gradle's own explanation, for problems that are not about the code."""
    hit = re.search(r"\* What went wrong:\n(.*?)\n\n", log, re.S)
    return hit.group(1).strip().splitlines()[:6] if hit else []


def tests():
    count, failed = 0, []
    for path in sorted(glob.glob("app/build/test-results/testDebugUnitTest/*.xml")):
        for case in ET.parse(path).getroot().iter("testcase"):
            count += 1
            bad = case.find("failure")
            if bad is None:
                bad = case.find("error")
            if bad is None:
                continue
            lines = (bad.text or "").splitlines()
            message = (bad.get("message") or (lines[0] if lines else "")).strip().splitlines()[:3]
            # The first line of our own code says where to look.
            at = next((line.strip() for line in lines if "com.workspacehub.launcher" in line and ".kt:" in line), "")
            failed.append((case.get("classname", "").split(".")[-1], case.get("name"), " / ".join(message)[:300], (re.search(r"\((\w+\.kt:\d+)\)", at) or [None, ""])[1]))
    return count, failed


log = open(LOG, errors="replace").read()
errors = compile_errors(log)
count, failed = tests()
out = [f"# {ABOUT}".rstrip(), ""]
if errors:
    out += [f"**{len(errors)} compile errors**", ""] + [f"- {line}" for line in errors[:MOST]]
elif not count:
    out += ["**No tests ran**", ""] + went_wrong(log)
elif failed:
    out += [f"**{len(failed)} of {count} tests failed**", ""] + [f"- {name}: {title} ({at})\n  {message}" for name, title, message, at in failed[:MOST]]
else:
    out += [f"All {count} tests passed."]
hidden = max(len(errors), len(failed)) - MOST
if hidden > 0:
    out += [f"- and {hidden} more"]
open(OUT, "w").write("\n".join(out) + "\n")
print("\n".join(out))

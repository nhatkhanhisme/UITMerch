#!/usr/bin/env python3
"""Checks that security-check.py retries a failed Maven resolve and still fails when it keeps failing. No network."""
import importlib.util, pathlib, sys

spec = importlib.util.spec_from_file_location('security_check', pathlib.Path(__file__).with_name('security-check.py'))
sc = importlib.util.module_from_spec(spec)
spec.loader.exec_module(sc)
sc.MAVEN_RETRY_PAUSE = 0


class Result:
    def __init__(self, code):
        self.returncode, self.stdout = code, ''


def flaky(failures):
    calls = []

    def run(command, cwd=None):
        calls.append(command)
        if len(calls) <= failures:
            return Result(1)
        output = next(a for a in command if a.startswith('-DoutputFile=')).split('=', 1)[1]
        pathlib.Path(output).write_text(''.join(f'org.example:lib{i}:jar:1.0:runtime\n' for i in range(25)))
        return Result(0)
    return run, calls


run, calls = flaky(2)
sc.run = run
assert len(sc.maven_inventory()) == 25 and len(calls) == 3, 'two transient failures must be absorbed'

run, calls = flaky(99)
sc.run = run
try:
    sc.maven_inventory()
except RuntimeError as error:
    assert 'dependency resolution failed' in str(error) and len(calls) == sc.MAVEN_ATTEMPTS
else:
    sys.exit('a persistent failure must fail the scan')
print('security-check retry: ok')

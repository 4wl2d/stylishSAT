#!/usr/bin/env python3
"""Check that a connected Android test run executed every deterministic test without a failure or skip.

The Gradle task alone is not enough: an empty selection or a skipped class still ends successfully.
"""
import argparse
from pathlib import Path
import re
import sys
import xml.etree.ElementTree as ElementTree

SOURCES = Path(__file__).resolve().parents[2] / 'app/src/androidTest/java'
PACKAGES = ('com.tomilov.stylishsat.data', 'com.tomilov.stylishsat.ui')


def written(package):
    files = (SOURCES / package.replace('.', '/')).rglob('*.kt')
    return sum(len(re.findall(r'^\s*@Test\b', f.read_text(encoding='utf-8'), re.MULTILINE)) for f in files)


def problems(results):
    cases = [case for report in sorted(results.rglob('TEST-*.xml')) for case in ElementTree.parse(report).iter('testcase')]
    found = []
    for case in cases:
        for outcome in ('failure', 'error', 'skipped'):
            if case.find(outcome) is not None:
                found.append(f"{outcome}: {case.get('classname')}.{case.get('name')}")
    for package in PACKAGES:
        ran = sum(case.get('classname', '').startswith(package + '.') for case in cases)
        expected = written(package)
        print(f'{package}: {ran} of {expected} tests ran')
        if not ran or ran < expected:
            found.append(f'incomplete run: {package}')
    return found


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('results', type=Path, help='folder with the TEST-*.xml reports')
    errors = problems(parser.parse_args().results)
    print('\n'.join(errors) or 'PASS', file=sys.stderr if errors else sys.stdout)
    sys.exit(1 if errors else 0)

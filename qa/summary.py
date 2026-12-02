from pathlib import Path
import xml.etree.ElementTree as ET
import json
root = Path('/all-reports')
failed = False
for stage in ('unit', 'frontend', 'integration', 'e2e'):
    files = sorted((root / stage).glob('*.xml'))
    totals = dict(tests=0, failures=0, errors=0, skipped=0)
    for path in files:
        tree = ET.parse(path).getroot()
        suites = [tree] if tree.tag == 'testsuite' else tree.findall('testsuite')
        for suite in suites:
            for k in totals:
                totals[k] += int(suite.get(k, 0))
    print(stage, totals)
    failed |= not files or totals['tests'] <= totals['skipped'] or bool(totals['failures'] or totals['errors'])
for rate in (5, 150):
    path = root / 'load' / f'k6-{rate}.json'
    if not path.exists():
        print(f'{rate} RPS: missing report')
        failed = True
        continue
    metrics = json.loads(path.read_text())['metrics']
    print(f'{rate} RPS:')
    for name in ('http_reqs','http_req_failed','checks','dropped_iterations', 'http_req_duration{operation:status}', 'http_req_duration{operation:history}'):
        item = metrics.get(name, {})
        print(' ', name, item.get('values', {}), item.get('thresholds', {}))
    failed |= any(not t.get('ok', False) for m in metrics.values() for t in m.get('thresholds', {}).values())
raise SystemExit(int(failed))

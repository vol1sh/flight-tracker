"""HTTP integration through real Nginx/Spring/Postgres/Redis; only supplier is stubbed."""
import json
from datetime import datetime
import socket
import time
import urllib.error
import urllib.request
import xml.etree.ElementTree as ET
from pathlib import Path

DATE = '2026-10-25'
OTHER = '2026-10-26'
BASE = 'http://frontend/api/v1/flights'
ADMIN = 'http://wiremock:8080/__admin'
results = []


def http(url, method='GET', payload=None):
    data = None if payload is None else json.dumps(payload).encode()
    req = urllib.request.Request(url, data=data, method=method,
                                 headers={'Content-Type': 'application/json'})
    try:
        with urllib.request.urlopen(req, timeout=30) as resp:
            status, body = resp.status, resp.read()
    except urllib.error.HTTPError as exc:
        status, body = exc.code, exc.read()
    try:
        return status, json.loads(body)
    except (ValueError, UnicodeError):
        return status, body.decode(errors='replace')


def require(condition, description):
    if not condition:
        raise AssertionError(description)
    results.append(description)
    print('PASS:', description, flush=True)


def admin(path, method='GET', payload=None):
    status, body = http(ADMIN + path, method, payload)
    if status not in (200, 201, 204):
        raise RuntimeError(f'WireMock {method} {path}: {status} {body}')
    return body


def clear_cache():
    # This Redis belongs only to the disposable QA project.
    with socket.create_connection(('redis', 6379), timeout=5) as conn:
        conn.sendall(b'*1\r\n$7\r\nFLUSHDB\r\n')
        if conn.recv(100) != b'+OK\r\n':
            raise RuntimeError('QA Redis FLUSHDB failed')


def stub(code, date, state='scheduled', delay=0, status=200, priority=10):
    body = {'data': [{'flight_date': date, 'flight_status': state,
                     'flight': {'iata': code},
                     'departure': {'iata': 'SVO', 'airport': 'Sheremetyevo', 'timezone': 'UTC',
                                   'scheduled': f'{date}T10:00:00+00:00', 'delay': delay},
                     'arrival': {'iata': 'LED', 'airport': 'Pulkovo', 'timezone': 'UTC',
                                 'scheduled': f'{date}T12:00:00+00:00', 'delay': delay}}]}
    if status != 200:
        body = {'error': {'code': 'server_error', 'message': 'Controlled QA outage'}}
    admin('/mappings', 'POST', {'priority': priority,
          'request': {'method': 'GET', 'urlPath': '/v1/flights',
                      'queryParameters': {'flight_iata': {'equalTo': code},
                                          'flight_date': {'equalTo': date}}},
          'response': {'status': status, 'jsonBody': body,
                       'headers': {'Content-Type': 'application/json'}}})


def flight(code, date=DATE, history=False):
    return http(f'{BASE}/{code}{"/history" if history else ""}?date={date}')


def check_flight(code, date, expected, delay, degraded=False):
    status, body = flight(code, date)
    require(status == 200 and isinstance(body, dict), f'{code}/{date} HTTP 200')
    require(body.get('flightDate') == date and body.get('status') == expected
            and body.get('flightIata') == code.upper().replace('-', '')
            and body.get('departureAirport') == 'SVO' and body.get('arrivalAirport') == 'LED'
            and body.get('delayMinutes') == delay and body.get('isDegraded') is degraded
            and bool(body.get('lastSyncedAt')), f'{code}/{date} status, identity, airports, delay, degradation')
    return body


def scenario():
    for _ in range(60):
        try:
            admin('/mappings')
            break
        except (OSError, RuntimeError):
            time.sleep(2)
    else:
        raise RuntimeError('WireMock not ready')
    admin('/mappings', 'DELETE')
    admin('/mappings', 'POST', {'priority': 100, 'request': {'method': 'GET', 'urlPath': '/v1/flights'},
                               'response': {'status': 200, 'jsonBody': {'data': []},
                                            'headers': {'Content-Type': 'application/json'}}})
    stub('QX9101', DATE)
    stub('QX9101', OTHER, 'landed', 5)
    stub('QX9102', DATE, 'landed', 5)
    stub('QX9103', DATE, 'active', 20)
    clear_cache()
    status, _ = http('http://frontend/')
    require(status == 200, 'Frontend HTTP 200')
    check_flight('qx-9101', DATE, 'SCHEDULED', 0)
    check_flight('QX9101', OTHER, 'LANDED', 5)
    check_flight('QX9101', DATE, 'SCHEDULED', 0)
    status, history = flight('QX9101', DATE, True)
    require(status == 200 and len(history) == 1 and history[0]['newStatus'] == 'SCHEDULED',
            'Initial observation stored once; repeated search does not duplicate history')
    stub('QX9101', DATE, 'active', 30, priority=5)
    clear_cache()
    changed = check_flight('QX9101', DATE, 'DELAYED', 30)
    status, history = flight('QX9101', DATE, True)
    require(status == 200 and len(history) == 2 and history[0]['newStatus'] == 'DELAYED'
            and history[0]['previousStatus'] == 'SCHEDULED', 'Status change persisted in history')
    status, history = flight('QX9101', OTHER, True)
    require(status == 200 and len(history) == 1 and history[0]['newStatus'] == 'LANDED',
            'Same number on another date has independent history')
    require(http(f'{BASE}/INVALID?date={DATE}')[0] == 400, 'Invalid number returns 400')
    require(http(f'{BASE}/QX9101')[0] == 400, 'Missing date returns 400')
    require(flight('QX9199')[0] == 404, 'Confirmed missing flight returns 404')
    stub('QX9101', DATE, status=500, priority=1)
    stub('QX9198', DATE, status=500, priority=1)
    clear_cache()
    fallback = check_flight('QX9101', DATE, 'DELAYED', 30, degraded=True)
    # PostgreSQL timestamps are microsecond-precision; the Java response may carry nanoseconds.
    before = datetime.fromisoformat(changed['lastSyncedAt'].replace('Z', '+00:00'))
    after = datetime.fromisoformat(fallback['lastSyncedAt'].replace('Z', '+00:00'))
    require(fallback.get('dataFresh') is False and abs((after - before).total_seconds()) <= 0.000001,
            'Provider failure preserves last verified timestamp and marks data stale')
    require(flight('QX9198')[0] == 503, 'Provider failure without saved flight returns 503')
    status, history = flight('QX9101', DATE, True)
    require(status == 200 and len(history) == 2, 'Fallback creates no fake history')
    # Warm separate load fixtures. Terminal and non-terminal paths exercise different service logic.
    check_flight('QX9102', DATE, 'LANDED', 5)
    check_flight('QX9103', DATE, 'DELAYED', 20)


if __name__ == '__main__':
    suite = ET.Element('testsuite', name='CourseworkHttpIntegration')
    error = None
    try:
        scenario()
    except Exception as exc:
        error = exc
        print('FAIL:', repr(exc), flush=True)
    finally:
        for name in results:
            ET.SubElement(suite, 'testcase', name=name, classname='CourseworkHttpIntegration')
        if error:
            case = ET.SubElement(suite, 'testcase', name='scenario', classname='CourseworkHttpIntegration')
            ET.SubElement(case, 'failure', message=str(error)).text = repr(error)
        suite.set('tests', str(len(results) + bool(error)))
        suite.set('failures', str(int(bool(error))))
        suite.set('errors', '0')
        suite.set('skipped', '0')
        ET.ElementTree(suite).write('/reports/junit.xml', encoding='utf-8', xml_declaration=True)
    if error:
        raise SystemExit(1)

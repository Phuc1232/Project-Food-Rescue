"""Run isolated live repository E2Es. Requires Docker, JDK 21, Python, OpenSSL and built backend bootJar.
Creates disposable PostgreSQL/Mailpit containers; never attaches to an existing application database.
Logs and per-case JUnit XML are saved under CODE/tmp/live-e2e-*/. No real email or payment provider is used.
"""
import argparse, base64, json, os, shutil, socket, subprocess, sys, tempfile, time, urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]
CASES = {
    'RemotePlanningE2ETest': 'staff', 'RemoteAuthE2ETest': None, 'RemoteCustomerE2ETest': 'offer',
    'RemoteOwnerE2ETest': 'owner', 'RemoteStaffE2ETest': 'staff', 'RemoteFollowUpE2ETest': 'staff',
    'RemoteMissingUseCasesE2ETest': 'staff', 'RemoteCoverE2ETest': 'staff', 'RemoteComplaintE2ETest': 'staff',
    'RemoteNotificationE2ETest': 'staff', 'RemoteSettlementE2ETest': 'staff', 'RemoteAdminE2ETest': 'admin',
}

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--classes', nargs='*', choices=CASES, default=list(CASES))
    args = parser.parse_args()
    for port in (8081, 5439, 8025, 1026):
        with socket.socket() as sock:
            if sock.connect_ex(('127.0.0.1', port)) == 0: raise SystemExit(f'Port {port} is already used; refusing to reuse an existing service.')
    existing = subprocess.check_output(['docker', 'ps', '-a', '--format', '{{.Names}}'], text=True).splitlines()
    if any(n in existing for n in ('fr-fe-e2e-db', 'fr-fe-e2e-mail')): raise SystemExit('A named E2E container already exists; refusing to replace it.')
    (ROOT / 'tmp').mkdir(exist_ok=True)
    work = Path(tempfile.mkdtemp(prefix='live-e2e-', dir=ROOT / 'tmp'))
    print(f'Logs: {work}', flush=True)
    java_home = os.environ.get('JAVA_HOME', 'C:/Program Files/Java/jdk-21')
    java = Path(java_home) / 'bin' / ('java.exe' if os.name == 'nt' else 'java')
    openssl = shutil.which('openssl')
    if not openssl: raise SystemExit('OpenSSL is required to generate disposable JWT keys.')
    env = os.environ.copy()
    env.update(JAVA_HOME=str(java_home), PYTHONIOENCODING='utf-8', PYTHONUTF8='1')
    env.setdefault('GRADLE_USER_HOME', str(Path.home() / '.gradle'))
    def command(cmd, log, **kwargs):
        with (work / log).open('wb') as output:
            subprocess.run([str(x) for x in cmd], env=env, stdout=output, stderr=subprocess.STDOUT, check=True, **kwargs)
    command([openssl, 'genpkey', '-algorithm', 'RSA', '-pkeyopt', 'rsa_keygen_bits:2048', '-out', work / 'private.pem'], 'keys.log')
    command([openssl, 'pkey', '-in', work / 'private.pem', '-pubout', '-out', work / 'public.pem'], 'public-key.log')
    secret = lambda: base64.b64encode(os.urandom(32)).decode()
    db_password = secret()
    env.update(DB_URL='jdbc:postgresql://localhost:5439/foodrescue_e2e', DB_USER='e2e', DB_PASSWORD=db_password,
        SPRING_PROFILES_ACTIVE='dev', PORT='8081', MAIL_HOST='localhost', MAIL_PORT='1026', MAIL_STARTTLS='false',
        MAIL_USERNAME='', MAIL_PASSWORD='', PAYMENT_GATEWAY='fake', PAYOS_CLIENT_ID='', PAYOS_API_KEY='', PAYOS_CHECKSUM_KEY='',
        JWT_PRIVATE_KEY_LOCATION=(work / 'private.pem').as_uri(), JWT_PUBLIC_KEY_LOCATION=(work / 'public.pem').as_uri(),
        JWT_KEY_ID='disposable-e2e', RATE_LIMIT_KEY_SECRET=secret(), PICKUP_CODE_ACTIVE_KEY_ID='e2e',
        PICKUP_CODE_KEYS='e2e:' + secret(), PAYOUT_ACCOUNT_ACTIVE_KEY_ID='e2e', PAYOUT_ACCOUNT_KEYS='e2e:' + secret(),
        FILE_STORAGE_DIR=str(work / 'uploads'), FOODRESCUE_E2E_BASE_URL='http://localhost:8081/', FOODRESCUE_E2E_MAILPIT='http://localhost:8025')
    containers = []; backend = None; results = []
    wrapper = ROOT / 'android' / ('gradlew.bat' if os.name == 'nt' else 'gradlew')
    try:
        command([wrapper, '-p', ROOT / 'android', 'compileDebugUnitTestKotlin', '--no-configuration-cache', '--console=plain'], 'compile.log', cwd=ROOT)
        containers.append(subprocess.check_output(['docker', 'run', '-d', '--name', 'fr-fe-e2e-db', '-p', '127.0.0.1:5439:5432',
            '-e', 'POSTGRES_USER=e2e', '-e', 'POSTGRES_DB=foodrescue_e2e', '-e', 'POSTGRES_PASSWORD=' + db_password, 'postgres:16-alpine3.22'], text=True).strip())
        containers.append(subprocess.check_output(['docker', 'run', '-d', '--name', 'fr-fe-e2e-mail', '-p', '127.0.0.1:8025:8025',
            '-p', '127.0.0.1:1026:1025', 'axllent/mailpit@sha256:23a2ef85bc50853ab3093645d1d64679afd8887e89da5e48a88940c172591a4e'], text=True).strip())
        for _ in range(60):
            if subprocess.run(['docker', 'exec', 'fr-fe-e2e-db', 'pg_isready', '-U', 'e2e'], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL).returncode == 0: break
            time.sleep(1)
        backend_log = (work / 'backend.log').open('wb')
        flags = subprocess.CREATE_NO_WINDOW if os.name == 'nt' else 0
        backend = subprocess.Popen([str(java), '-Xmx512m', '-jar', str(ROOT / 'backend/build/libs/foodrescue-backend.jar')],
            cwd=work, env=env, stdout=backend_log, stderr=subprocess.STDOUT, creationflags=flags)
        for _ in range(180):
            if backend.poll() is not None: raise RuntimeError('Backend stopped; inspect backend.log')
            try:
                with urllib.request.urlopen('http://localhost:8081/actuator/health/readiness', timeout=3) as response:
                    if response.status == 200: break
            except Exception: time.sleep(1)
        else: raise RuntimeError('Backend readiness timed out')
        print('Isolated backend ready', flush=True)
        for case in args.classes:
            subprocess.run(['docker', 'exec', 'fr-fe-e2e-db', 'psql', '-U', 'e2e', '-d', 'foodrescue_e2e', '-c', 'delete from auth_rate_limit'], check=True, stdout=subprocess.DEVNULL)
            seed = CASES[case]
            env.pop('FOODRESCUE_E2E_SETUP', None)
            if seed:
                fixture = work / (case + '.json')
                result = subprocess.run([sys.executable, str(Path(__file__).parent / ('setup_' + seed + '.py'))], env=env, capture_output=True)
                (work / (case + '-seed.log')).write_bytes(result.stderr)
                if result.returncode:
                    results.append({'case': case, 'passed': False, 'stage': 'seed'})
                    raise RuntimeError(f'{case}: seed failed; inspect seed log')
                setup = json.loads(result.stdout)
                fixture.write_text(json.dumps(setup), encoding='utf-8')
                env['FOODRESCUE_E2E_SETUP'] = str(fixture)
                if seed == 'offer':
                    env.update(FOODRESCUE_E2E_CUSTOMER_EMAIL=setup['customerEmail'], FOODRESCUE_E2E_PASSWORD=setup['password'], FOODRESCUE_E2E_BATCH_ID=setup['batchId'])
            print('Running ' + case, flush=True)
            try:
                wrapper = ROOT / 'android' / ('gradlew.bat' if os.name == 'nt' else 'gradlew')
                command([wrapper, '-p', ROOT / 'android', 'testDebugUnitTest', '--tests', 'com.foodrescue.app.e2e.' + case,
                    '--no-configuration-cache', '--console=plain', '--rerun'], case + '.log', cwd=ROOT)
                xml = ROOT / 'android/app/build/test-results/testDebugUnitTest' / ('TEST-com.foodrescue.app.e2e.' + case + '.xml')
                import xml.etree.ElementTree as ET
                report = ET.parse(xml).getroot()
                if int(report.get('skipped', 0)): raise RuntimeError('E2E was unexpectedly skipped')
                shutil.copyfile(xml, work / xml.name)
                results.append({'case': case, 'passed': True})
                print('Passed ' + case, flush=True)
            except Exception:
                failed_xml = ROOT / 'android/app/build/test-results/testDebugUnitTest' / ('TEST-com.foodrescue.app.e2e.' + case + '.xml')
                if failed_xml.exists(): shutil.copyfile(failed_xml, work / failed_xml.name)
                results.append({'case': case, 'passed': False})
                print('FAILED ' + case + ' (see log)', flush=True)
        (work / 'summary.json').write_text(json.dumps(results, indent=2), encoding='utf-8')
        if not all(r['passed'] for r in results): raise SystemExit(1)
    finally:
        if backend is not None:
            backend.terminate()
            try: backend.wait(timeout=20)
            except subprocess.TimeoutExpired: backend.kill(); backend.wait()
            backend_log.close()
        (work / 'summary.json').write_text(json.dumps(results, indent=2), encoding='utf-8')
        # Only remove the exact container IDs created above, never a user's pre-existing container.
        for container in reversed(containers): subprocess.run(['docker', 'rm', '-f', container], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        # Disposable private keys and fixture credentials do not need to survive the test run.
        for file in list(work.glob('*.pem')) + list(work.glob('Remote*.json')): file.unlink(missing_ok=True)

if __name__ == '__main__': main()

"""Real HTTP, signed pairing and disposable PostgreSQL. Requires cryptography and PostgreSQL binaries."""
import argparse
from base64 import urlsafe_b64encode
from pathlib import Path
import secrets
import tempfile
from uuid import uuid4

from cryptography.hazmat.primitives.asymmetric.ed25519 import Ed25519PrivateKey
from cryptography.hazmat.primitives.serialization import Encoding, PublicFormat
from verify_device import worker_call
from verify_first_batch import Browser, JAR, account, create_account, free_port, platform, postgres
from verify_git_jobs import Driver, call


def encode(value):
    return urlsafe_b64encode(value).rstrip(b'=').decode()


class Device:
    def __init__(self, owner, origin, mode):
        self.origin, self.owner = origin, owner
        self.key = Ed25519PrivateKey.generate()
        code = owner.post('/api/devices/pair', expected=201)['code']
        self.binding = worker_call(origin, '/api/worker/pair', dict(
            code=code, name='Local fixture', mode=mode, protocolVersion='1',
            proofPublicKey=encode(self.key.public_key().public_bytes(Encoding.DER, PublicFormat.SubjectPublicKeyInfo))), expected=201)

    def poll(self, status='available', expected=200, **options):
        return call(self.origin, self.binding['token'], '/api/worker/poll',
                    dict(protocolVersion='1', availableSlots=1, active=[], codexStatus=status, **options), expected)

    def proof(self):
        c = self.owner.post('/api/devices/challenge', expected=201)
        device = self.binding['deviceId']
        payload = '\n'.join(['agentship-device-proof-v1', device, c['challengeId'], c['nonce'], self.origin])
        return dict(deviceId=device, challengeId=c['challengeId'], signature=encode(self.key.sign(payload.encode())))


def verify(owner, origin):
    project = owner.get('/api/projects')['items'][0]['id']
    req = owner.post('/api/objects/requirements', dict(name='Private feature',
                     data=dict(projectId=project, description='Local feature')), 201)
    flow = owner.post('/api/objects/flows', dict(name='Local flow', data=dict(stages=[
        dict(id=str(uuid4()), name='End', nodes=[dict(id=str(uuid4()), name='End', type='end', dependencies=[])])])), 201)
    request = dict(requirementId=req['id'], requirementVersion=req['version'], workflowId=flow['id'],
                   workflowVersion=flow['workflowVersion'], workType='feature')
    device = Device(owner, origin, 'local')
    device.poll('not_required', 400)
    device.poll('unavailable')
    body = dict(request, deviceProof=device.proof())
    assert owner.post('/api/runs', body, 409)['error']['code'] == 'CODEX_UNAVAILABLE'
    device.poll()
    owner.post('/api/runs', dict(body, githubNamespace='unexpected'), 400)
    run = owner.post('/api/runs', body, 201)['runId']
    job = device.poll()['jobs'][0]
    assert job['input']['gitPlan']['provider'] == 'local'
    assert job['input']['gitPlan']['repositoryName'] == 'local/agentship-' + req['id']
    assert 'githubNamespace' not in job['input']
    other = Device(owner, origin, 'local')
    other.poll()
    rejected = owner.post('/api/runs', dict(request, deviceProof=other.proof()), 409)
    assert rejected['error']['code'] == 'LOCAL_REPOSITORY_DEVICE_REQUIRED'
    first = Driver(origin, dict(mode='local', requirement=req['id'], token=device.binding['token']), job)
    step = job['input']['gitOperations'][0]
    first.authorize(step)
    first.event('failure', dict(reasonCode='GIT_OPERATION_FAILED', message='private input', retryable=False,
                                external=first.evidence(step, 'confirmed_failure')))
    failed = owner.get('/api/runs/' + run)
    assert failed['state'] == 'needs_attention'
    assert 'private input' not in str(failed) and 'state directory' in failed['blocker']
    assert device.poll()['jobs'] == []

    retry = owner.post('/api/runs', dict(request, deviceProof=device.proof()), 201)
    retry_job = device.poll()['jobs'][0]
    assert retry_job['input']['gitOperations'][0]['operationKey'] != step['operationKey']
    driver = Driver(origin, first.data, retry_job)
    driver.success()
    saved = owner.get('/api/runs/' + retry['runId'])
    assert saved['git']['repository']['provider'] == 'local'
    assert saved['gitPreparation']['state'] == 'ready'
    assert owner.get('/api/runs/' + run)['gitPreparation']['steps'][0]['state'] == 'failed'
    assert not owner.get('/api/objects/requirements/' + req['id']).get('repository')
    owner.post('/api/runs', dict(request, deviceProof=other.proof()), 409)
    repeat = owner.post('/api/runs', dict(request, deviceProof=device.proof()), 201)
    reused = device.poll()['jobs'][0]['input']['gitOperations'][0]
    assert reused['state'] == 'succeeded'
    assert reused['operationKey'] == retry_job['input']['gitOperations'][0]['operationKey']
    assert repeat['runId'] != run

    demo = Device(owner, origin, 'demo')
    demo.poll('not_required')
    owner.post('/api/runs', dict(request, deviceProof=demo.proof(), githubNamespace='legacy'), 201)
    seeded = demo.poll('not_required')['jobs'][0]
    demo_driver = Driver(origin, dict(mode='demo', requirement=req['id'], token=demo.binding['token']), seeded)
    demo_driver.success()
    resumed = owner.post('/api/runs', dict(request, deviceProof=demo.proof()), 201)
    resumed_plan = owner.get('/api/runs/' + resumed['runId'])['gitPlan']
    assert resumed_plan['repositoryName'] == 'legacy/agentship-' + req['id'], 'preserve existing demo namespace'
    repeated = demo.poll('not_required')['jobs'][0]
    assert repeated['input']['gitOperations'][0]['state'] == 'succeeded'

    github = Device(owner, origin, 'codex')
    github.poll(expected=409)
    github.poll(privateRepositoryCreation=True)
    owner.post('/api/runs', dict(request, deviceProof=github.proof()), 400)
    real = owner.post('/api/runs', dict(request, githubNamespace='owner', deviceProof=github.proof()), 201)
    github_plan = owner.get('/api/runs/' + real['runId'])['gitPlan']
    assert github_plan['provider'] == 'github' and github_plan['visibility'] == 'private'
    assert owner.get('/api/runs/' + run)['mode'] == 'local'
    print('PASS signed local setup, device pin, confirmed failure recovery, namespace reuse and GitHub capability fencing')


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('--java', type=Path, required=True)
    parser.add_argument('--pg-bin', type=Path, required=True)
    parser.add_argument('--jar', type=Path, default=JAR)
    args = parser.parse_args()
    with tempfile.TemporaryDirectory(prefix='git-local-') as folder:
        scratch = Path(folder)
        with postgres(args.pg_bin, scratch) as port:
            with platform(args.java, args.jar, scratch, port, free_port(), secrets.token_urlsafe(40), 'v9') as origin:
                owner = Browser(origin)
                create_account(owner, account('local_owner', 913))
                verify(owner, origin)

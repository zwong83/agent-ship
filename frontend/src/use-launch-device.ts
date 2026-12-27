import { useEffect, useState } from 'react';
import { ApiError, request } from './api';
import { localDeviceProof, type DeviceChallenge, type DeviceStatus } from './run-api';

type WorkerStatus = Omit<DeviceStatus, 'id'> & {
  deviceId: string;
  executeAgents?: boolean;
  executeGit?: boolean;
};

type LaunchDevice = { device?: DeviceStatus; message?: string };

async function readWorker(signal: AbortSignal): Promise<WorkerStatus> {
  const response = await fetch('http://127.0.0.1:4781/status', {
    credentials: 'omit', cache: 'no-store', signal, redirect: 'error',
  });
  if (!response.ok) throw new Error('Worker unavailable');
  return response.json();
}

async function checkDevice(signal: AbortSignal): Promise<LaunchDevice> {
  const [worker, devices] = await Promise.all([
    readWorker(signal), request<{ items: DeviceStatus[] }>('/devices', { signal }),
  ]);
  const device = devices.items.find(item => item.id === worker.deviceId && item.mode === worker.mode);
  if (!device) return { message: 'This worker is not paired to your account. Open Local devices to pair it.' };
  if (device.connectivity !== 'online' || worker.connectivity !== 'online') {
    return { message: 'The worker is offline. Restart it with the same state directory and wait for its next heartbeat.' };
  }
  if (worker.executeGit === false || worker.executeAgents === false) {
    return { message: 'Restart this worker with --execute-git and --execute-agents to run a workflow.' };
  }
  if (device.mode !== 'demo' && (worker.codexStatus !== 'available' || device.codexStatus !== 'available')) {
    return { message: 'Install the Codex CLI and sign in on this computer. Wait for the next worker heartbeat.' };
  }
  return { device };
}

export function useLaunchDevice(linked: boolean, paused: boolean, onUnauthorized: () => void) {
  const [state, setState] = useState<LaunchDevice>({ message: 'Checking this computer’s worker…' });
  useEffect(() => {
    if (paused) return;
    const control = new AbortController();
    let pending = false;
    async function refresh() {
      if (pending || document.hidden) return;
      pending = true;
      try {
        const next = await checkDevice(AbortSignal.any([control.signal, AbortSignal.timeout(5000)]));
        if (!control.signal.aborted) setState(next);
      } catch (error) {
        if (control.signal.aborted) return;
        if (error instanceof ApiError && error.status === 401) onUnauthorized();
        else setState({ message: 'Cannot reach the worker. Open Local devices, start the paired worker on port 4781 and allow local network access.' });
      } finally { pending = false; }
    }
    void refresh();
    const timer = window.setInterval(refresh, 10000);
    document.addEventListener('visibilitychange', refresh);
    return () => {
      control.abort();
      window.clearInterval(timer);
      document.removeEventListener('visibilitychange', refresh);
    };
  }, [onUnauthorized, paused]);

  const { device } = state;
  const incompatible = linked && device?.mode === 'local';
  const needsNamespace = device?.mode === 'codex' && !linked;
  const message = state.message ?? (incompatible
    ? 'This requirement links to GitHub. Restart the GitHub worker or choose an unlinked requirement.'
    : device?.mode === 'local' ? 'Local Git with real Codex agents. The repository stays on this device.'
    : device?.mode === 'demo' ? 'Local Git demo with simulated agent results. No GitHub changes.'
    : linked ? 'The worker will reuse the linked GitHub repository with its existing visibility.'
    : 'The worker will create a private GitHub repository.');
  return { device, ready: !!device && !incompatible, needsNamespace, message };
}

export async function launchProof(device: DeviceStatus, csrf: string) {
  const challenge = await request<DeviceChallenge>('/devices/challenge', { method: 'POST', csrf });
  const proof = await localDeviceProof(challenge);
  if (proof.deviceId !== device.id) throw new Error('The worker changed. Check the execution mode before starting again.');
  return proof;
}

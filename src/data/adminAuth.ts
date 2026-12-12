const STORAGE_KEY_PIN_HASH = 'factory_audit_pin_credentials_v1';
const STORAGE_KEY_LOCKOUT = 'factory_audit_pin_lockout_v1';

export const MIN_PIN_LENGTH = 4;
export const MAX_PIN_LENGTH = 6;
export const MAX_FAILED_ATTEMPTS = 5;
export const LOCKOUT_DURATION_MS = 30_000;
const PBKDF2_ITERATIONS = 120_000;

interface StoredPinCredentials {
  salt: string;
  hash: string;
  iterations: number;
}

interface LockoutState {
  failedAttempts: number;
  lockedUntil: number;
}

export type PinVerifyResult =
  | { status: 'SUCCESS' }
  | { status: 'INVALID_PIN'; attemptsRemaining: number; failedAttempts: number }
  | { status: 'LOCKED_OUT'; remainingMs: number }
  | { status: 'NO_PIN_SET' };

export type PinSetResult =
  | { status: 'SUCCESS' }
  | { status: 'INVALID_FORMAT'; message: string }
  | { status: 'MISMATCH'; message: string };

export type ChangePinResult =
  | { status: 'SUCCESS' }
  | { status: 'UNAUTHORIZED'; message: string }
  | { status: 'NO_PIN_SET'; message: string }
  | { status: 'INVALID_CURRENT_PIN'; attemptsRemaining: number; message: string }
  | { status: 'LOCKED_OUT'; remainingMs: number }
  | { status: 'INVALID_NEW_FORMAT'; message: string }
  | { status: 'MISMATCH'; message: string };

function bytesToBase64(bytes: Uint8Array): string {
  let binary = '';
  for (let i = 0; i < bytes.length; i++) {
    binary += String.fromCharCode(bytes[i]);
  }
  return btoa(binary);
}

function base64ToBytes(base64: string): Uint8Array {
  const binary = atob(base64);
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) {
    bytes[i] = binary.charCodeAt(i);
  }
  return bytes;
}

function timingSafeEqual(a: Uint8Array, b: Uint8Array): boolean {
  if (a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) {
    diff |= a[i] ^ b[i];
  }
  return diff === 0;
}

export function isValidPinFormat(pin: string): boolean {
  return /^\d{4,6}$/.test(pin);
}

export async function derivePinHash(
  pin: string,
  salt: Uint8Array,
  iterations: number = PBKDF2_ITERATIONS,
): Promise<Uint8Array> {
  const encoder = new TextEncoder();
  const keyMaterial = await crypto.subtle.importKey(
    'raw',
    encoder.encode(pin),
    'PBKDF2',
    false,
    ['deriveBits'],
  );
  const derivedBits = await crypto.subtle.deriveBits(
    {
      name: 'PBKDF2',
      salt: salt.buffer as ArrayBuffer,
      iterations,
      hash: 'SHA-256',
    },
    keyMaterial,
    256,
  );
  return new Uint8Array(derivedBits);
}

export async function hashNewPin(pin: string): Promise<StoredPinCredentials> {
  const salt = new Uint8Array(16);
  crypto.getRandomValues(salt);
  const hashBytes = await derivePinHash(pin, salt, PBKDF2_ITERATIONS);
  return {
    salt: bytesToBase64(salt),
    hash: bytesToBase64(hashBytes),
    iterations: PBKDF2_ITERATIONS,
  };
}

export async function verifyPinAgainstCredentials(
  pin: string,
  creds: StoredPinCredentials,
): Promise<boolean> {
  try {
    const salt = base64ToBytes(creds.salt);
    const expected = base64ToBytes(creds.hash);
    const actual = await derivePinHash(pin, salt, creds.iterations || PBKDF2_ITERATIONS);
    return timingSafeEqual(actual, expected);
  } catch {
    return false;
  }
}

export interface AdminAuthSnapshot {
  isAdmin: boolean;
  isPinConfigured: boolean;
  failedAttempts: number;
  lockedUntil: number;
}

type AuthListener = (snapshot: AdminAuthSnapshot) => void;

class AdminAuthService {
  // Strictly in-memory session state — resets to false on page reload / app restart
  private _isAdmin = false;
  private listeners = new Set<AuthListener>();

  private readCredentials(): StoredPinCredentials | null {
    try {
      const raw = localStorage.getItem(STORAGE_KEY_PIN_HASH);
      if (!raw) return null;
      const parsed = JSON.parse(raw) as Partial<StoredPinCredentials>;
      if (typeof parsed.salt === 'string' && typeof parsed.hash === 'string') {
        return {
          salt: parsed.salt,
          hash: parsed.hash,
          iterations: typeof parsed.iterations === 'number' ? parsed.iterations : PBKDF2_ITERATIONS,
        };
      }
      return null;
    } catch {
      return null;
    }
  }

  private readLockout(): LockoutState {
    try {
      const raw = localStorage.getItem(STORAGE_KEY_LOCKOUT);
      if (!raw) return { failedAttempts: 0, lockedUntil: 0 };
      const parsed = JSON.parse(raw) as Partial<LockoutState>;
      return {
        failedAttempts: typeof parsed.failedAttempts === 'number' ? parsed.failedAttempts : 0,
        lockedUntil: typeof parsed.lockedUntil === 'number' ? parsed.lockedUntil : 0,
      };
    } catch {
      return { failedAttempts: 0, lockedUntil: 0 };
    }
  }

  private writeLockout(state: LockoutState): void {
    try {
      localStorage.setItem(STORAGE_KEY_LOCKOUT, JSON.stringify(state));
    } catch {
      // Ignore storage quota errors
    }
  }

  private notify(): void {
    const snap = this.getSnapshot();
    this.listeners.forEach((listener) => listener(snap));
  }

  getSnapshot(): AdminAuthSnapshot {
    const lockout = this.readLockout();
    const now = Date.now();
    const activeLock = lockout.lockedUntil > now ? lockout.lockedUntil : 0;
    const attempts = activeLock > 0 ? lockout.failedAttempts : (lockout.lockedUntil > 0 && lockout.lockedUntil <= now ? 0 : lockout.failedAttempts);
    return {
      isAdmin: this._isAdmin,
      isPinConfigured: this.readCredentials() !== null,
      failedAttempts: attempts,
      lockedUntil: activeLock,
    };
  }

  subscribe(listener: AuthListener): () => void {
    this.listeners.add(listener);
    return () => {
      this.listeners.delete(listener);
    };
  }

  getLockoutRemainingMs(now: number = Date.now()): number {
    const lockout = this.readLockout();
    if (lockout.lockedUntil > now) {
      return lockout.lockedUntil - now;
    }
    return 0;
  }

  async setInitialPin(pin: string, confirmPin: string): Promise<PinSetResult> {
    if (!isValidPinFormat(pin)) {
      return {
        status: 'INVALID_FORMAT',
        message: 'PIN must be 4 to 6 numeric digits.',
      };
    }
    if (pin !== confirmPin) {
      return {
        status: 'MISMATCH',
        message: 'PINs do not match. Please try again.',
      };
    }

    const credentials = await hashNewPin(pin);
    localStorage.setItem(STORAGE_KEY_PIN_HASH, JSON.stringify(credentials));
    this.writeLockout({ failedAttempts: 0, lockedUntil: 0 });
    this._isAdmin = true;
    this.notify();
    return { status: 'SUCCESS' };
  }

  async verifyPin(pin: string, now: number = Date.now()): Promise<PinVerifyResult> {
    const creds = this.readCredentials();
    if (!creds) {
      return { status: 'NO_PIN_SET' };
    }

    const lockout = this.readLockout();
    if (lockout.lockedUntil > now) {
      return { status: 'LOCKED_OUT', remainingMs: lockout.lockedUntil - now };
    }

    // Reset expired lockout counter before checking
    const currentAttempts = lockout.lockedUntil > 0 && lockout.lockedUntil <= now ? 0 : lockout.failedAttempts;

    const matched = isValidPinFormat(pin) && (await verifyPinAgainstCredentials(pin, creds));
    if (matched) {
      this.writeLockout({ failedAttempts: 0, lockedUntil: 0 });
      this._isAdmin = true;
      this.notify();
      return { status: 'SUCCESS' };
    }

    const nextAttempts = currentAttempts + 1;
    if (nextAttempts >= MAX_FAILED_ATTEMPTS) {
      const lockedUntil = now + LOCKOUT_DURATION_MS;
      this.writeLockout({ failedAttempts: nextAttempts, lockedUntil });
      this.notify();
      return { status: 'LOCKED_OUT', remainingMs: LOCKOUT_DURATION_MS };
    }

    this.writeLockout({ failedAttempts: nextAttempts, lockedUntil: 0 });
    this.notify();
    return {
      status: 'INVALID_PIN',
      attemptsRemaining: MAX_FAILED_ATTEMPTS - nextAttempts,
      failedAttempts: nextAttempts,
    };
  }

  async changePin(
    currentPin: string,
    newPin: string,
    confirmNewPin: string,
    now: number = Date.now(),
  ): Promise<ChangePinResult> {
    if (!this._isAdmin) {
      return {
        status: 'UNAUTHORIZED',
        message: 'Admin login is required to change your PIN.',
      };
    }
    if (!isValidPinFormat(newPin)) {
      return {
        status: 'INVALID_NEW_FORMAT',
        message: 'New PIN must be 4 to 6 numeric digits.',
      };
    }
    if (newPin !== confirmNewPin) {
      return {
        status: 'MISMATCH',
        message: 'New PIN confirmation does not match.',
      };
    }

    const verified = await this.verifyPin(currentPin, now);
    if (verified.status === 'NO_PIN_SET') {
      return { status: 'NO_PIN_SET', message: 'No admin PIN is configured.' };
    }
    if (verified.status === 'LOCKED_OUT') {
      return { status: 'LOCKED_OUT', remainingMs: verified.remainingMs };
    }
    if (verified.status === 'INVALID_PIN') {
      return {
        status: 'INVALID_CURRENT_PIN',
        attemptsRemaining: verified.attemptsRemaining,
        message: `Current PIN is incorrect. ${verified.attemptsRemaining} attempt(s) remaining.`,
      };
    }

    const credentials = await hashNewPin(newPin);
    localStorage.setItem(STORAGE_KEY_PIN_HASH, JSON.stringify(credentials));
    this.writeLockout({ failedAttempts: 0, lockedUntil: 0 });
    this.notify();
    return { status: 'SUCCESS' };
  }

  logout(): void {
    this._isAdmin = false;
    this.notify();
  }

  isAdminSession(): boolean {
    return this._isAdmin;
  }
}

export const adminAuthService = new AdminAuthService();

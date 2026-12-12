import { Client, ClientStatus, getClientStatus, getCompletionPercent, getLotsPending } from '../types/models';

export enum LotRuleViolation {
  NEGATIVE_PROCESSED = 'NEGATIVE_PROCESSED',
  EXCEEDS_LOTS_SENT = 'EXCEEDS_LOTS_SENT',
  NEGATIVE_SENT = 'NEGATIVE_SENT',
  BELOW_LOTS_PROCESSED = 'BELOW_LOTS_PROCESSED',
}

export interface LotRuleError {
  violation: LotRuleViolation;
  message: string;
}

export type LotUpdateResult =
  | { ok: true; client: Client; changed: boolean }
  | { ok: false; reason: 'UNAUTHORIZED'; message: string }
  | { ok: false; reason: 'NOT_FOUND'; message: string }
  | { ok: false; reason: 'RULE_VIOLATION'; violation: LotRuleViolation; message: string };

export function validateLotsProcessed(
  newValue: number,
  currentLotsSent: number,
): LotRuleError | null {
  if (!Number.isInteger(newValue) || newValue < 0) {
    return {
      violation: LotRuleViolation.NEGATIVE_PROCESSED,
      message: 'Processed lots cannot be negative.',
    };
  }
  if (newValue > currentLotsSent) {
    return {
      violation: LotRuleViolation.EXCEEDS_LOTS_SENT,
      message: `Processed lots cannot exceed lots sent (${currentLotsSent}).`,
    };
  }
  return null;
}

export function validateLotsSent(
  newValue: number,
  currentLotsProcessed: number,
): LotRuleError | null {
  if (!Number.isInteger(newValue) || newValue < 0) {
    return {
      violation: LotRuleViolation.NEGATIVE_SENT,
      message: 'Lots sent cannot be negative.',
    };
  }
  if (newValue < currentLotsProcessed) {
    return {
      violation: LotRuleViolation.BELOW_LOTS_PROCESSED,
      message: `Lots sent cannot be less than processed lots (${currentLotsProcessed}).`,
    };
  }
  return null;
}

export function computeLotMetrics(lotsSent: number, lotsProcessed: number): {
  pending: number;
  percent: number;
  status: ClientStatus;
} {
  return {
    pending: getLotsPending({ lotsSent, lotsProcessed }),
    percent: getCompletionPercent({ lotsSent, lotsProcessed }),
    status: getClientStatus({ lotsSent, lotsProcessed }),
  };
}

/**
 * Coalesces rapid +/- stepper deltas within [windowMs] (default 1500ms) into a single
 * commit callback so audit history is never spammed while preserving exact final state.
 */
export class DebouncedDeltaAccumulator {
  private pendingDelta = 0;
  private timer: ReturnType<typeof setTimeout> | null = null;

  constructor(
    private readonly windowMs: number = 1500,
    private readonly onCommit: (delta: number) => void,
  ) {}

  getPendingDelta(): number {
    return this.pendingDelta;
  }

  add(delta: number): void {
    this.pendingDelta += delta;
    if (this.timer !== null) {
      clearTimeout(this.timer);
      this.timer = null;
    }
    if (this.pendingDelta !== 0) {
      this.timer = setTimeout(() => {
        this.flush();
      }, this.windowMs);
    }
  }

  pauseTimer(): void {
    if (this.timer !== null) {
      clearTimeout(this.timer);
      this.timer = null;
    }
  }

  clearWithoutCommit(): void {
    this.pauseTimer();
    this.pendingDelta = 0;
  }

  flush(): number {
    this.pauseTimer();
    const delta = this.pendingDelta;
    this.pendingDelta = 0;
    if (delta !== 0) {
      this.onCommit(delta);
    }
    return delta;
  }
}

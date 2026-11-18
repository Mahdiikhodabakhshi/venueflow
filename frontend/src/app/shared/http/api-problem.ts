import { HttpErrorResponse } from '@angular/common/http';

export interface ApiProblem {
  status: number;
  /** Human-readable message that is safe to show. */
  message: string;
  /** Optional machine-readable conflict/error code from ProblemDetail (e.g. INSUFFICIENT_CAPACITY). */
  code: string | null;
  /** Optional remaining capacity returned by 409 capacity conflicts. */
  remainingCapacity: number | null;
  /** True when the server indicates a temporary lock contention (HTTP 503). */
  retryable: boolean;
  /** Field name to message, from the backend ProblemDetail "errors" map. */
  fieldErrors: Record<string, string>;
}

/** Normalises HttpErrorResponse (including the backend's ProblemDetail body) for display. */
export function toApiProblem(error: unknown): ApiProblem {
  if (error instanceof HttpErrorResponse) {
    if (error.status === 0) {
      return {
        status: 0,
        message: 'Cannot reach the server. Is the backend running?',
        code: null,
        remainingCapacity: null,
        retryable: false,
        fieldErrors: {},
      };
    }
    const body = error.error as {
      detail?: unknown;
      errors?: unknown;
      code?: unknown;
      remainingCapacity?: unknown;
      retryable?: unknown;
    } | null;
    const fieldErrors: Record<string, string> = {};
    if (body && typeof body.errors === 'object' && body.errors !== null) {
      for (const [key, value] of Object.entries(body.errors)) {
        if (typeof value === 'string') fieldErrors[key] = value;
      }
    }
    const detail = body && typeof body.detail === 'string' ? body.detail : null;
    const code = body && typeof body.code === 'string' ? body.code : null;
    const remainingCapacity =
      body && typeof body.remainingCapacity === 'number' ? body.remainingCapacity : null;
    const retryable = error.status === 503 || Boolean(body && typeof body.retryable === 'boolean' && body.retryable);

    let message: string;
    switch (error.status) {
      case 400:
        message = detail ?? 'Check the highlighted fields and try again.';
        break;
      case 401:
        message = 'Your session expired or sign in is required. Sign in before trying again.';
        break;
      case 403:
        message = 'Your account does not have permission to perform this action.';
        break;
      case 404:
        message = 'This item is unavailable or could not be found.';
        break;
      case 409:
        message = code === 'INSUFFICIENT_CAPACITY' && remainingCapacity === 0
          ? 'This event has sold out. Refresh the availability before deciding what to do next.'
          : detail ?? 'The item changed while you were working. Refresh and review the latest state.';
        break;
      case 503:
        message = 'The server is busy. Your request was not repeated; review the latest state before trying again.';
        break;
      default:
        message = error.status >= 500
          ? 'The server could not complete the request. Review the latest state before trying again.'
          : detail ?? `The request failed (HTTP ${error.status}).`;
    }

    return {
      status: error.status,
      message,
      code,
      remainingCapacity,
      retryable,
      fieldErrors,
    };
  }
  return {
    status: -1,
    message: 'An unexpected error occurred.',
    code: null,
    remainingCapacity: null,
    retryable: false,
    fieldErrors: {},
  };
}

import { HttpErrorResponse } from '@angular/common/http';

export interface ApiProblem {
  status: number;
  /** Human-readable message that is safe to show. */
  message: string;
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
        fieldErrors: {},
      };
    }
    const body = error.error as { detail?: unknown; errors?: unknown } | null;
    const fieldErrors: Record<string, string> = {};
    if (body && typeof body.errors === 'object' && body.errors !== null) {
      for (const [key, value] of Object.entries(body.errors)) {
        if (typeof value === 'string') fieldErrors[key] = value;
      }
    }
    const detail = body && typeof body.detail === 'string' ? body.detail : null;
    return {
      status: error.status,
      message: detail ?? `The request failed (HTTP ${error.status}).`,
      fieldErrors,
    };
  }
  return { status: -1, message: 'An unexpected error occurred.', fieldErrors: {} };
}

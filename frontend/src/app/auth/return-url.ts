const ORIGIN = 'https://venueflow.local';
const DISALLOWED_PREFIXES = ['/access-denied', '/oauth2', '/login', '/api'];

/**
 * Validates that a candidate return URL is a safe internal application route.
 * Rejects external hosts, protocol-relative URLs, backslashes, control chars, and auth loop paths.
 */
export function sanitizeReturnUrl(
  candidate: string | null | undefined,
  fallback = '/events',
): string {
  if (!candidate) {
    return fallback;
  }
  const trimmed = candidate.trim();
  if (
    !trimmed.startsWith('/') ||
    trimmed.startsWith('//') ||
    trimmed.startsWith('/\\') ||
    trimmed.includes('\\') ||
    /[\u0000-\u001F\u007F]/.test(trimmed)
  ) {
    return fallback;
  }

  try {
    const parsed = new URL(trimmed, ORIGIN);
    if (parsed.origin !== ORIGIN) {
      return fallback;
    }
    const normalizedPath = parsed.pathname;
    const isLoopOrBackendPath = DISALLOWED_PREFIXES.some(
      (prefix) => normalizedPath === prefix || normalizedPath.startsWith(`${prefix}/`),
    );
    if (isLoopOrBackendPath) {
      return fallback;
    }
    return `${parsed.pathname}${parsed.search}${parsed.hash}`;
  } catch {
    return fallback;
  }
}

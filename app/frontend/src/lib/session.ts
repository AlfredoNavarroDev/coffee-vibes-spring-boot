/** Solo estas respuestas de /auth/me dicen que el token ya no sirve; un fallo de red o del servidor, no. */
export function isSessionInvalid(error: unknown): boolean {
  const status = (error as { status?: number } | null)?.status;
  return status === 401 || status === 404;
}

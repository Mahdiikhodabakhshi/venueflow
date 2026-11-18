export type ApplicationRole = 'CUSTOMER' | 'ADMIN';

export interface CurrentUser {
  issuer: string;
  subject: string;
  username: string | null;
  name: string | null;
  email: string | null;
  roles: ApplicationRole[];
}

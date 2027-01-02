import type { ReactNode } from 'react';
import type { AccessView, Permission } from '../api/generated/model';
import { AccessContext } from './access';

export const AS_OPERATOR: Permission[] = [
  'SEE_PICTURE',
  'SEE_RESTRICTED',
  'SEE_RECORDS',
  'SEE_FEEDS',
  'HANDLE_TRAFFIC',
];

/** For tests: `render(…, allow(AS_OPERATOR))` shows something as its user would see it. */
export function allow(permissions: Permission[]) {
  const view: AccessView = {
    userName: 'op-7',
    role: 'OPERATOR',
    permissions,
    emergencyRole: 'SUPERVISOR',
    emergencyAccess: null,
  };
  return {
    wrapper: ({ children }: { children: ReactNode }) => (
      <AccessContext.Provider value={{ view, failed: false }}>{children}</AccessContext.Provider>
    ),
  };
}

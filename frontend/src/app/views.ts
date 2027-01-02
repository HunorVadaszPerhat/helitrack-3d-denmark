import { useMay } from '../auth/access';

/** The pages that are of use to this user (Sub-Task 3.6.2). The first one is the home page. */
export function useViews(): { path: string; name: string }[] {
  const picture = useMay('SEE_PICTURE');
  const records = useMay('SEE_RECORDS');
  const feeds = useMay('SEE_FEEDS');
  const audit = useMay('SEE_AUDIT');
  return [
    ...(picture ? [{ path: '/traffic', name: 'Traffic' }, { path: '/globe', name: '3D Globe' }] : []),
    ...(picture || records ? [{ path: '/offshore', name: 'Offshore' }] : []),
    ...(feeds ? [{ path: '/feeds', name: 'Feed Status' }] : []),
    ...(audit ? [{ path: '/audit', name: 'Audit' }] : []),
  ];
}

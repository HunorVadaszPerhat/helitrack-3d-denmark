import type { ReleaseLabel } from '../api/generated/model';

/** Says "label", because RESTRICTED is also a type of airspace. OPEN is the normal case. */
export function withLabel(text: string, label: ReleaseLabel): string {
  return label === 'OPEN' ? text : `${text} [LABEL ${label}]`;
}

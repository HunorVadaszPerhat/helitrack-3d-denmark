import { useEffect, useState } from 'react';

/** Device pixels per CSS pixel. Browser zoom changes it: 200% on a normal screen gives 2. */
export function useDevicePixelRatio(): number {
  const [ratio, setRatio] = useState(window.devicePixelRatio);
  useEffect(() => {
    const update = () => setRatio(window.devicePixelRatio);
    window.addEventListener('resize', update); // Zooming changes the page size as well
    return () => window.removeEventListener('resize', update);
  }, []);
  return ratio;
}

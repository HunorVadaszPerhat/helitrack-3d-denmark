/**
 * Lazy-loaded 3D globe feature route (Sub-Task 1.5.3).
 *
 * Loaded via {@code React.lazy} from {@code App.tsx} so CesiumJS and Resium (added in Sub-Task
 * 1.6.1) stay strictly in an on-demand async chunk outside the initial startup bundle.
 */
export default function GlobePage() {
  return (
    <section className="ht-panel">
      <h1>3D Globe — Danish &amp; North Sea Airspace</h1>
      <p className="ht-muted">
        This route is code-split on demand. CesiumJS and Resium will mount here in Feature 1.6
        without inflating the initial operator console bundle.
      </p>
    </section>
  );
}

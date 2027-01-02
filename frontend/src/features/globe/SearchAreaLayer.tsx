import {
  ArcType,
  Cartesian2,
  Cartesian3,
  ClassificationType,
  Color,
  LabelStyle,
  PolylineDashMaterialProperty,
  VerticalOrigin,
} from 'cesium';
import { Fragment, useMemo } from 'react';
import {
  EllipseGraphics,
  Entity,
  LabelGraphics,
  PointGraphics,
  PolylineGraphics,
} from 'resium';
import type { SearchAreaView, SearchCircleView } from '../../api/generated/model';
import { formatUtcMinute } from '../offshore/flightPlanModel';
import { withLabel } from '../../shared/releaseLabel';
import { circlePoints } from './searchCircles';

const LINE = Color.fromCssColorString('#fb923c');
const FILL = LINE.withAlpha(0.25);
const DASHES = new PolylineDashMaterialProperty({ color: LINE, dashLength: 12 });
const METRES_PER_NM = 1852;

/**
 * Search areas on the globe (Sub-Task 3.5.4): filled with a solid edge now, dashed for later, and
 * the last position. Lines and words carry the meaning, not the colour (HT-HMI-02).
 */
export function SearchAreaLayer({ areas }: { areas: SearchAreaView[] }) {
  return (
    <>
      {areas.map(({ flightId, callsign, provenance, label, circles, lastPosition }) => (
        <Fragment key={flightId}>
          <Entity
            position={Cartesian3.fromDegrees(lastPosition.longitude, lastPosition.latitude)}
          >
            <PointGraphics
              pixelSize={9}
              color={Color.WHITE}
              outlineColor={Color.BLACK}
              outlineWidth={3}
            />
            <LabelGraphics
              text={`LAST POSITION ${withLabel(callsign, label)}\n${formatUtcMinute(lastPosition.at)} [${provenance}]`}
              font="700 12px ui-monospace, SFMono-Regular, Menlo, monospace"
              style={LabelStyle.FILL_AND_OUTLINE}
              fillColor={Color.WHITE}
              outlineColor={Color.BLACK}
              outlineWidth={3}
              showBackground={true}
              backgroundColor={Color.fromCssColorString('#7c2d12').withAlpha(0.85)}
              verticalOrigin={VerticalOrigin.TOP}
              pixelOffset={new Cartesian2(0, 12)}
            />
          </Entity>
          {circles.map((circle) => (
            <Circle key={circle.minutesAhead} circle={circle} />
          ))}
        </Fragment>
      ))}
    </>
  );
}

function Circle({ circle }: { circle: SearchCircleView }) {
  const now = circle.minutesAhead === 0;
  const radius = circle.radiusNm * METRES_PER_NM;
  // There is a new answer every second, but drawing on the terrain takes longer than that. So a
  // circle is only drawn again when it has moved by about 100 metres.
  const latitude = Number(circle.latitude.toFixed(3));
  const longitude = Number(circle.longitude.toFixed(3));
  const centre = useMemo(
    () => Cartesian3.fromDegrees(longitude, latitude),
    [latitude, longitude]
  );
  const edge = useMemo(
    () =>
      Cartesian3.fromDegreesArray(
        circlePoints({ latitude, longitude, radiusNm: circle.radiusNm })
      ),
    [latitude, longitude, circle.radiusNm]
  );
  return (
    <Entity position={centre}>
      {now && (
        <EllipseGraphics
          semiMajorAxis={radius}
          semiMinorAxis={radius}
          material={FILL}
          classificationType={ClassificationType.TERRAIN}
        />
      )}
      <PolylineGraphics
        positions={edge}
        width={now ? 4 : 2}
        material={now ? LINE : DASHES}
        arcType={ArcType.GEODESIC}
        clampToGround={true}
      />
    </Entity>
  );
}

import { Cartesian2, Cartesian3, Color, LabelStyle } from 'cesium';
import { Entity, LabelGraphics, PointGraphics } from 'resium';
import type { ExternalContact } from '../../api/generated/model';
import { formatDataAge } from '../../shared/aviationFormat';

interface ExternalContactLayerProps {
  contacts: ExternalContact[];
}

/**
 * What other tactical systems reported (Sub-Task 3.3.5). A plain dot and not an APP-6 symbol, so
 * that nobody takes an unverified contact for one of our tracks.
 */
export function ExternalContactLayer({ contacts }: ExternalContactLayerProps) {
  return (
    <>
      {contacts.map((contact) => (
        <Entity
          key={contact.uid}
          position={Cartesian3.fromDegrees(contact.longitude, contact.latitude)}
        >
          <PointGraphics
            pixelSize={10}
            color={Color.BLACK}
            outlineColor={Color.WHITE}
            outlineWidth={3}
          />
          <LabelGraphics
            text={
              `${contact.callsign ?? contact.uid} [EXTERNAL · ${contact.provenance}]\n` +
              `claims ${contact.claimedAffiliation} · ${formatDataAge(contact.ageSeconds)}`
            }
            font="600 12px ui-monospace, SFMono-Regular, Menlo, monospace"
            style={LabelStyle.FILL_AND_OUTLINE}
            fillColor={Color.WHITE}
            outlineColor={Color.BLACK}
            outlineWidth={3}
            showBackground={true}
            backgroundColor={Color.fromCssColorString('#374151').withAlpha(0.85)}
            pixelOffset={new Cartesian2(0, 30)}
          />
        </Entity>
      ))}
    </>
  );
}

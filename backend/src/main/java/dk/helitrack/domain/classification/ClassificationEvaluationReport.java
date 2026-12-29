package dk.helitrack.domain.classification;

import java.util.List;
import java.util.Objects;

/**
 * Computes helicopter classification precision, recall, F1 score, confusion counts, and unknown
 * preservation over a labelled evaluation dataset (Sub-Task 1.3.4).
 */
public record ClassificationEvaluationReport(
    int totalSamples,
    int truePositives,
    int falsePositives,
    int falseNegatives,
    int trueNegatives,
    int labelledUnknowns,
    int preservedUnknowns) {

  /** A single ground-truth labelled test aircraft paired with its predicted decision. */
  public record SampleEvaluation(
      String sampleId, AircraftClass expected, AircraftClassification predicted) {
    public SampleEvaluation {
      Objects.requireNonNull(sampleId, "sampleId must not be null");
      Objects.requireNonNull(expected, "expected must not be null");
      Objects.requireNonNull(predicted, "predicted must not be null");
    }
  }

  public static ClassificationEvaluationReport evaluate(List<SampleEvaluation> evaluations) {
    Objects.requireNonNull(evaluations, "evaluations must not be null");
    int tp = 0;
    int fp = 0;
    int fn = 0;
    int tn = 0;
    int labelledUnknown = 0;
    int preservedUnknown = 0;

    for (SampleEvaluation eval : evaluations) {
      AircraftClass actual = eval.expected();
      AircraftClass pred = eval.predicted().aircraftClass();

      if (actual == AircraftClass.UNKNOWN) {
        labelledUnknown++;
        if (pred == AircraftClass.UNKNOWN) {
          preservedUnknown++;
        } else if (pred == AircraftClass.HELICOPTER) {
          fp++;
        }
      } else if (actual == AircraftClass.HELICOPTER) {
        if (pred == AircraftClass.HELICOPTER) {
          tp++;
        } else {
          fn++;
        }
      } else {
        // actual == NON_HELICOPTER
        if (pred == AircraftClass.HELICOPTER) {
          fp++;
        } else {
          tn++;
        }
      }
    }

    return new ClassificationEvaluationReport(
        evaluations.size(), tp, fp, fn, tn, labelledUnknown, preservedUnknown);
  }

  /** Helicopter precision: {@code TP / (TP + FP)}. */
  public double precision() {
    int denom = truePositives + falsePositives;
    return denom == 0 ? 0.0 : (double) truePositives / denom;
  }

  /** Helicopter recall: {@code TP / (TP + FN)}. */
  public double recall() {
    int denom = truePositives + falseNegatives;
    return denom == 0 ? 0.0 : (double) truePositives / denom;
  }

  /** Harmonic mean of helicopter precision and recall. */
  public double f1Score() {
    double p = precision();
    double r = recall();
    return (p + r) == 0.0 ? 0.0 : (2.0 * p * r) / (p + r);
  }

  /** Fraction of labelled UNKNOWN aircraft that remained UNKNOWN (target: 1.0). */
  public double unknownPreservationRate() {
    return labelledUnknowns == 0 ? 1.0 : (double) preservedUnknowns / labelledUnknowns;
  }

  /** Formatted plain-English summary suitable for logs and test verification output. */
  public String summary() {
    return String.format(
        "Helicopter classification report (%d aircraft): precision=%.1f%% (%d/%d), recall=%.1f%%"
            + " (%d/%d), F1=%.1f%%, TN=%d, unknownPreserved=%d/%d (%.1f%%)",
        totalSamples,
        precision() * 100.0,
        truePositives,
        truePositives + falsePositives,
        recall() * 100.0,
        truePositives,
        truePositives + falseNegatives,
        f1Score() * 100.0,
        trueNegatives,
        preservedUnknowns,
        labelledUnknowns,
        unknownPreservationRate() * 100.0);
  }
}

package dev.mobdiag.core.hypothesis;

import java.util.List;

/**
 * Output of the {@link HypothesisEngine}: ranked hypotheses plus recommended
 * follow-up experiments and the limitations that bound every conclusion.
 */
public record DiagnosisResult(
        List<Hypothesis> hypotheses,
        List<String> recommendedExperiments,
        List<String> limitations) {
}

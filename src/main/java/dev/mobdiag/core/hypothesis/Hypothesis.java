package dev.mobdiag.core.hypothesis;

import java.util.ArrayList;
import java.util.List;

/**
 * A single candidate explanation for the observed behaviour, with a confidence,
 * the facts that support it, and the alternative explanations it competes with.
 * Hypotheses are interpretation, never fact — the report keeps them separate
 * from the measured numbers.
 */
public final class Hypothesis {

    private final String id;
    private final String title;
    private final double confidence;
    private final String explanation;
    private final List<String> supportingFacts = new ArrayList<>();
    private final List<String> alternatives = new ArrayList<>();

    public Hypothesis(String id, String title, double confidence, String explanation) {
        this.id = id;
        this.title = title;
        this.confidence = Math.max(0, Math.min(1, confidence));
        this.explanation = explanation;
    }

    public Hypothesis fact(String fact) {
        supportingFacts.add(fact);
        return this;
    }

    public Hypothesis alternative(String alt) {
        alternatives.add(alt);
        return this;
    }

    public String id() { return id; }
    public String title() { return title; }
    public double confidence() { return confidence; }
    public String explanation() { return explanation; }
    public List<String> supportingFacts() { return supportingFacts; }
    public List<String> alternatives() { return alternatives; }

    public String confidenceLabel() {
        if (confidence >= 0.75) return "high";
        if (confidence >= 0.5) return "medium";
        if (confidence >= 0.3) return "low";
        return "very low";
    }
}

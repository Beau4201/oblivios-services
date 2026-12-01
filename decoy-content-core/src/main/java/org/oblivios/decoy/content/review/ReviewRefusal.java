// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.review;

import org.oblivios.decoy.content.check.Violation;

/**
 * An edit of the review that the planner does not apply: a malformed pin, an item that does not exist, or an edit
 * that makes the plan break a rule. {@link #violation()} names the rule and the origins of the two clashing facts.
 */
public final class ReviewRefusal extends IllegalArgumentException {
    private static final long serialVersionUID = 1L;

    private final transient Violation violation;

    public ReviewRefusal(String message) {
        this(new Violation("REVIEW", message));
    }

    public ReviewRefusal(Violation violation) {
        super(violation.ruleId() + ": " + violation.detail());
        this.violation = violation;
    }

    public Violation violation() {
        return violation;
    }
}

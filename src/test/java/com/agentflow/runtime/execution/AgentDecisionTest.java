package com.agentflow.runtime.execution;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentDecisionTest {

    @Test
    void createsValidatedToolAndFinalDecisions() {
        assertThat(AgentDecision.tool("weather", "Hangzhou").type())
                .isEqualTo(AgentDecision.Type.TOOL);
        assertThat(AgentDecision.finalAnswer("done").type())
                .isEqualTo(AgentDecision.Type.FINAL);
    }

    @Test
    void rejectsIncompleteDecisions() {
        assertThatThrownBy(() -> AgentDecision.tool("", "input"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AgentDecision.finalAnswer(" "))
                .isInstanceOf(IllegalArgumentException.class);
    }
}

package com.agentflow.runtime.prompt;

import java.util.List;

public interface PromptRegistry {
    PromptDefinition required(String qualifiedVersion);
    PromptDefinition active(String name);
    List<PromptDefinition> list();
}

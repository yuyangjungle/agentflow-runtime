package com.agentflow.runtime.prompt;

public record PromptDefinition(String name, String version, String template, boolean active) {
    public String qualifiedVersion() { return name + ":" + version; }
}

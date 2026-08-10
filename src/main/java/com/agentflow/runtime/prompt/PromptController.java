package com.agentflow.runtime.prompt;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/prompts")
public class PromptController {
    private final PromptRegistry promptRegistry;
    public PromptController(PromptRegistry promptRegistry) { this.promptRegistry = promptRegistry; }
    @GetMapping
    public List<PromptDefinition> list() { return promptRegistry.list(); }
}

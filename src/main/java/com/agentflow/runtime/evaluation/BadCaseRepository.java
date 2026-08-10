package com.agentflow.runtime.evaluation;

import java.util.List;

public interface BadCaseRepository {

    BadCase insert(BadCase badCase);

    List<BadCase> findAll();
}

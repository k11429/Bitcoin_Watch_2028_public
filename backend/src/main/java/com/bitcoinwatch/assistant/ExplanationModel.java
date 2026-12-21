package com.bitcoinwatch.assistant;

import java.util.List;

public interface ExplanationModel {
    String answer(ExplanationContext context, List<AssistantStore.Turn> history, String question);
}

package com.example.docintel.ai;

import java.util.List;

public interface AiGateway {
    List<float[]> embed(List<String> texts);
    String generate(String system, String user);
    String embeddingFingerprint();
}

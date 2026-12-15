package edu.ai_fog.security;

import edu.ai_fog.decision.GeminiDecisionEngine;
import edu.ai_fog.decision.GeminiGlobalDecisionEngine;

import javax.net.ssl.SSLContext;
import java.nio.file.Path;

/** Standalone process entry point for the mTLS-protected decision service. */
public final class DecisionGatewayMain {
    private DecisionGatewayMain() { }

    public static void main(String[] args) throws Exception {
        String password = required("AI_FOG_TLS_STORE_PASSWORD");
        Path keyStore = Path.of(required("AI_FOG_SERVER_KEYSTORE"));
        Path trustStore = Path.of(required("AI_FOG_SERVER_TRUSTSTORE"));
        Path audit = Path.of(System.getProperty("aiFog.output", "results"), "security-audit.csv");
        int port = Integer.parseInt(System.getenv().getOrDefault("AI_FOG_GATEWAY_PORT", "9443"));
        SSLContext tls = TlsSupport.context(keyStore, trustStore, password.toCharArray());
        String apiKey = System.getenv("GEMINI_API_KEY");
        String model = System.getenv().getOrDefault("GEMINI_MODEL", "gemini-decision-1");
        String customPrompt = System.getenv("AI_FOG_SYSTEM_PROMPT");
        SecureDecisionGateway gateway = new SecureDecisionGateway(port, tls,
                new GeminiDecisionEngine(apiKey, model, customPrompt),
                new GeminiGlobalDecisionEngine(apiKey, model, customPrompt), audit);
        Runtime.getRuntime().addShutdownHook(new Thread(gateway::close));
        gateway.start();
        System.out.printf("SECURE_GATEWAY listening=127.0.0.1:%d mtls=required pid=%d%n",
                gateway.port(), ProcessHandle.current().pid());
        Thread.currentThread().join();
    }

    private static String required(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) throw new IllegalStateException(name + " is required");
        return value;
    }
}

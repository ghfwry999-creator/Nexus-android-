package com.nexus.assistant.api;

public interface AIProvider {
    String getName();
    String sendVisionRequest(String prompt, byte[] jpegImage) throws Exception;
}

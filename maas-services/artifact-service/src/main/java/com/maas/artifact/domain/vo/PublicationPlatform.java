package com.maas.artifact.domain.vo;

/** 公开导出平台模板注册表。 */
public enum PublicationPlatform {

    /** Hugging Face。 */
    HUGGINGFACE("huggingface", "Hugging Face", true),
    /** ModelScope。 */
    MODELSCOPE("modelscope", "ModelScope", false);

    private final String code;
    private final String label;
    private final boolean modelIndex;

    PublicationPlatform(String code, String label, boolean modelIndex) {
        this.code = code;
        this.label = label;
        this.modelIndex = modelIndex;
    }

    public String code() { return code; }
    public String label() { return label; }
    public boolean modelIndex() { return modelIndex; }

    /** 按 code 解析。 */
    public static PublicationPlatform fromCode(String code) {
        for (PublicationPlatform platform : values()) {
            if (platform.code.equalsIgnoreCase(code)) return platform;
        }
        return null;
    }
}

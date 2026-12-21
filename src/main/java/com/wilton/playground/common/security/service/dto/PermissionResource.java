package com.wilton.playground.common.security.service.dto;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.springframework.util.StringUtils;

public class PermissionResource {
    private final String kind;
    private final String id;
    private final Map<String, PermissionAttribute> attributes;

    private PermissionResource(
            @Nullable String kind, @Nullable String id, @Nullable Map<String, PermissionAttribute> attributes) {
        if (!StringUtils.hasText(kind)) {
            throw new IllegalStateException("kind cannot be empty");
        }

        this.kind = kind;
        this.id = id;
        this.attributes = Objects.requireNonNullElse(attributes, Collections.emptyMap());
    }

    public String getKind() {
        return kind;
    }

    public String getId() {
        return id;
    }

    public Map<String, PermissionAttribute> getAttributes() {
        return attributes;
    }

    public static PermissionResource withMergedAttributes(
            PermissionResource base, Map<String, PermissionAttribute> additionalAttributes) {
        Map<String, PermissionAttribute> merged = new HashMap<>(base.getAttributes());
        merged.putAll(additionalAttributes);
        return PermissionResource.builder()
                .kind(base.getKind())
                .id(base.getId())
                .attributes(merged)
                .build();
    }

    public static Builder builder() {
        return new Builder();
    }

    public static class Builder {
        private String kind;
        private String id;
        private Map<String, PermissionAttribute> attributes;

        private Builder() {}

        public Builder kind(String kind) {
            this.kind = kind;
            return this;
        }

        public Builder id(String id) {
            this.id = id;
            return this;
        }

        public Builder attributes(Map<String, PermissionAttribute> attributes) {
            this.attributes = attributes;
            return this;
        }

        public Builder putAttribute(String key, PermissionAttribute value) {
            if (this.attributes == null) {
                this.attributes = new HashMap<>();
            }
            this.attributes.put(key, value);
            return this;
        }

        public PermissionResource build() {
            return new PermissionResource(kind, id, attributes);
        }
    }
}

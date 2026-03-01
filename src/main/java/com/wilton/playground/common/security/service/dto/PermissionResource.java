package com.wilton.playground.common.security.service.dto;

import java.util.HashMap;
import java.util.Map;
import org.apache.commons.collections4.MapUtils;
import org.springframework.util.StringUtils;

public class PermissionResource {
    private final String kind;
    private final String id;
    private final Map<String, PermissionAttribute> attributes;

    private PermissionResource(String kind, String id, Map<String, PermissionAttribute> attributes) {
        if (!StringUtils.hasText(kind)) {
            throw new IllegalStateException("kind cannot be empty");
        }

        this.kind = kind;
        this.id = id;
        this.attributes = MapUtils.emptyIfNull(attributes);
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

    /**
     * Returns a new PermissionResource combining the base resource's attributes with
     * the additional attributes. Values in {@code additionalAttributes} overwrite base
     * attributes with the same key. The base resource and the additional map are not mutated.
     *
     * @param base                 the base resource whose kind, id, and attributes are used as
     *                             the starting point
     * @param additionalAttributes attributes to overlay on top of the base attributes
     * @return a new PermissionResource with the merged attribute map
     */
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

        /**
         * Adds a single attribute entry to the resource. If no attributes map exists yet,
         * one is initialized. This does not replace the entire attributes map; use
         * {@link #attributes(Map)} to replace the entire map.
         *
         * @param key   the attribute key
         * @param value the attribute value
         * @return this builder
         */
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

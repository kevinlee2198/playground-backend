package com.wilton.playground.common.security;

import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import java.util.Map;

@FunctionalInterface
public interface ResourceAttributeEnricher {

    /**
     * Returns the resource attributes to include in the Cerbos authorization check.
     * These attributes are set on the resource and constitute the complete set of
     * relationship attributes the policy will evaluate.
     *
     * Implementations are responsible for fetching and shaping the relationship data
     * required by the Cerbos derived role conditions being evaluated.
     *
     * @return a non-null map of attribute key to PermissionAttribute value
     */
    Map<String, PermissionAttribute> enrich();
}

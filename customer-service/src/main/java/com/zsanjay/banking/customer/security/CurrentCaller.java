package com.zsanjay.banking.customer.security;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

public final class CurrentCaller {

    private CurrentCaller() {
    }

    /** The subject of the caller's token, or an empty string if there is none. */
    public static String id() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication == null || authentication.getName() == null ? "" : authentication.getName();
    }
}

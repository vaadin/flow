/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.spring.flowsecurity;

import java.util.Optional;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Component;

import com.vaadin.flow.spring.flowsecurity.data.UserInfo;
import com.vaadin.flow.spring.flowsecurity.service.UserInfoService;
import com.vaadin.flow.spring.security.AuthenticationContext;

@Component
public class SecurityUtils {

    @Autowired
    private UserInfoService userInfoService;
    @Autowired
    private SecurityConfig securityConfig;
    @Autowired
    private AuthenticationContext authenticationContext;

    public UserInfo getAuthenticatedUserInfo() {
        Optional<UserDetails> userDetails = authenticationContext
                .getAuthenticatedUser(UserDetails.class);
        if (userDetails.isEmpty()) {
            return null;
        }
        return userInfoService.findByUsername(userDetails.get().getUsername());
    }

    public void logout() {
        authenticationContext.logout();
    }

}

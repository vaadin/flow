/**
 * Copyright (C) 2000-2026 Vaadin Ltd
 *
 * This program is available under Vaadin Commercial License and Service Terms.
 *
 * See <https://vaadin.com/commercial-license-and-service-terms> for the full
 * license.
 */
package com.vaadin.flow.spring.flowsecurity.service;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import com.vaadin.flow.spring.flowsecurity.data.UserInfo;

@Service
public class UserInfoService {

    public static String ROLE_USER = "user";
    public static String ROLE_ADMIN = "admin";

    private static final ConcurrentMap<String, UserInfo> USER_INFO_CACHE = new ConcurrentHashMap<>(
            2);

    public UserInfoService(PasswordEncoder encoder) {
        USER_INFO_CACHE.putIfAbsent("emma",
                new UserInfo("emma", encoder.encode("emma"), "Emma the Admin",
                        "public/profiles/admin.svg", ROLE_ADMIN));
        USER_INFO_CACHE.putIfAbsent("john",
                new UserInfo("john", encoder.encode("john"), "John the User",
                        "public/profiles/user.svg", ROLE_USER));
    }

    public UserInfo findByUsername(String username) {
        return USER_INFO_CACHE.get(username);
    }

}

package com.chatme.registration.ratelimit.key;

public record SessionCreationKey(String phoneNumber, String collationKey) {
}

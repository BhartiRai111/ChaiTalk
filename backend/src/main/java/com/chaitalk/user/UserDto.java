package com.chaitalk.user;

public record UserDto(String id, String email, String name, String avatarFileId) {
    public static UserDto of(User u) {
        return new UserDto(u.id, u.email, u.name, u.avatarFileId);
    }
}

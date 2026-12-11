package com.chaitalk.workspace;

public enum Role {
    OWNER, ADMIN, MEMBER;

    public boolean canInvite() {
        return this != MEMBER;
    }
}

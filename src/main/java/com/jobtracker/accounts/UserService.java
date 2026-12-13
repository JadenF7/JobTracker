package com.jobtracker.accounts;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

@Service
public class UserService {

    private final AppUserRepository users;

    UserService(AppUserRepository users) {
        this.users = users;
    }

    @Transactional
    public AppUser recordSignIn(String googleSubject, String email, String name) {
        users.upsert(googleSubject, email, name);
        return users.findByGoogleSubject(googleSubject).orElseThrow();
    }

    @Transactional(readOnly = true)
    public Optional<Long> findIdForSubject(String googleSubject) {
        return users.findByGoogleSubject(googleSubject).map(AppUser::getId);
    }

    @Transactional(readOnly = true)
    public AppUser find(long userId) {
        return users.findById(userId).orElseThrow(AccountMissingException::new);
    }

    @Transactional
    public boolean delete(long userId) {
        return users.deleteAccount(userId) == 1;
    }
}

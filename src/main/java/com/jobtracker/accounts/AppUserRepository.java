package com.jobtracker.accounts;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;

public interface AppUserRepository extends JpaRepository<AppUser, Long> {

    @Modifying
    @Query(value = """
            INSERT INTO users (google_subject, email, name)
            VALUES (:googleSubject, :email, :name)
            ON CONFLICT (google_subject) DO UPDATE SET
              email = EXCLUDED.email,
              name  = EXCLUDED.name
            WHERE (users.email, users.name) IS DISTINCT FROM (EXCLUDED.email, EXCLUDED.name)
            """, nativeQuery = true)
    int upsert(String googleSubject, String email, String name);

    Optional<AppUser> findByGoogleSubject(String googleSubject);
}

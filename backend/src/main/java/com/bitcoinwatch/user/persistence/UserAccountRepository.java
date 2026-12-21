package com.bitcoinwatch.user.persistence;

import java.util.List;
import java.util.Optional;

import jakarta.persistence.LockModeType;

import com.bitcoinwatch.user.domain.UserAccount;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserAccountRepository extends JpaRepository<UserAccount, Long> {

    Optional<UserAccount> findByUsername(String username);

    boolean existsByUsername(String username);

    List<UserAccount> findAllByOrderByCreatedAtAsc();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select user from UserAccount user where user.username = :username")
    Optional<UserAccount> findByUsernameForUpdate(@Param("username") String username);
}

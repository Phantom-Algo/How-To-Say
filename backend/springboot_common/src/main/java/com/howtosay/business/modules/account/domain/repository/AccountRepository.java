package com.howtosay.business.modules.account.domain.repository;

import com.howtosay.business.modules.account.domain.entity.Account;
import java.util.Optional;

public interface AccountRepository {
    void register(Account account);
    Optional<Account> findByUsername(String username);
}

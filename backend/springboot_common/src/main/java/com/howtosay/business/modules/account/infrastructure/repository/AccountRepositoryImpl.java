package com.howtosay.business.modules.account.infrastructure.repository;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.howtosay.business.common.error.BusinessException;
import com.howtosay.business.common.error.ErrorCodeEnum;
import com.howtosay.business.modules.account.domain.entity.Account;
import com.howtosay.business.modules.account.domain.repository.AccountRepository;
import com.howtosay.business.modules.account.infrastructure.dataobject.UserDO;
import com.howtosay.business.modules.account.infrastructure.mapper.UserMapper;
import java.util.Optional;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Repository;

@Repository
public class AccountRepositoryImpl implements AccountRepository {
    private final UserMapper users;

    public AccountRepositoryImpl(UserMapper users) {
        this.users = users;
    }

    public void register(Account account) {
        var row = new UserDO();
        row.id = account.id();
        row.username = account.username();
        row.passwordHash = account.passwordHash();
        try {
            users.insert(row);
        } catch (DuplicateKeyException duplicate) {
            throw new BusinessException(ErrorCodeEnum.USERNAME_TAKEN);
        }
    }

    public Optional<Account> findByUsername(String username) {
        return Optional.ofNullable(users.selectOne(new QueryWrapper<UserDO>().eq("username", username)))
                .map(row -> new Account(row.id, row.username, row.passwordHash));
    }
}

package com.howtosay.business.modules.room.infrastructure.repository;

import com.howtosay.business.common.error.BusinessException;
import com.howtosay.business.common.error.ErrorCodeEnum;
import com.howtosay.business.modules.room.domain.entity.MemberProfile;
import com.howtosay.business.modules.room.domain.entity.RoomMember;
import com.howtosay.business.modules.room.domain.repository.RoomMemberRepository;
import com.howtosay.business.modules.room.infrastructure.converter.RoomConverter;
import com.howtosay.business.modules.room.infrastructure.mapper.RoomMemberMapper;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Repository;

@Repository
public class RoomMemberRepositoryImpl implements RoomMemberRepository {
    private final RoomMemberMapper members;

    public RoomMemberRepositoryImpl(RoomMemberMapper members) {
        this.members = members;
    }

    @Override
    public Optional<RoomMember> find(String roomId, String userId) {
        return Optional.ofNullable(RoomConverter.toDomain(members.selectOne(roomId, userId)));
    }

    @Override
    public List<MemberProfile> listActive(String roomId) {
        return members.listActive(roomId);
    }

    @Override
    public int countActive(String roomId) {
        return members.countActive(roomId);
    }

    @Override
    public void insert(RoomMember member) {
        if (members.insertMember(RoomConverter.toDo(member)) != 1) {
            throw new IllegalStateException("member insert failed");
        }
    }

    @Override
    public void rejoin(String roomId, String userId, long joinedAfterSeq) {
        if (members.rejoin(roomId, userId, joinedAfterSeq) != 1) {
            throw new IllegalStateException("member rejoin failed");
        }
    }

    @Override
    public void leave(String roomId, String userId, Instant leftAt) {
        if (members.leave(roomId, userId, RoomConverter.toDb(leftAt)) != 1) {
            throw new BusinessException(ErrorCodeEnum.FORBIDDEN);
        }
    }
}

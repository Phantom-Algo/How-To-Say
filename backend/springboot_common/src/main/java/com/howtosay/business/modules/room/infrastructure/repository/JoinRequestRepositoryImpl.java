package com.howtosay.business.modules.room.infrastructure.repository;

import com.howtosay.business.modules.room.domain.entity.JoinRequest;
import com.howtosay.business.modules.room.domain.entity.PendingApplicant;
import com.howtosay.business.modules.room.domain.repository.JoinRequestRepository;
import com.howtosay.business.modules.room.enums.RequestStatusEnum;
import com.howtosay.business.modules.room.infrastructure.converter.RoomConverter;
import com.howtosay.business.modules.room.infrastructure.mapper.JoinRequestMapper;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Repository;

@Repository
public class JoinRequestRepositoryImpl implements JoinRequestRepository {
    private final JoinRequestMapper requests;

    public JoinRequestRepositoryImpl(JoinRequestMapper requests) {
        this.requests = requests;
    }

    @Override
    public Optional<JoinRequest> findPending(String roomId, String userId) {
        return Optional.ofNullable(RoomConverter.toDomain(requests.selectPending(roomId, userId)));
    }

    @Override
    public Optional<JoinRequest> findById(String requestId) {
        return Optional.ofNullable(RoomConverter.toDomain(requests.selectById(requestId)));
    }

    @Override
    public void insert(JoinRequest request) {
        if (requests.insertRequest(RoomConverter.toDo(request)) != 1) {
            throw new IllegalStateException("join request insert failed");
        }
    }

    @Override
    public boolean updatePendingStatus(String requestId, RequestStatusEnum status) {
        return requests.resolvePending(requestId, status.name()) == 1;
    }

    @Override
    public void closePending(String roomId, String userId) {
        requests.closePending(roomId, userId);
    }

    @Override
    public void deleteByRoom(String roomId) {
        requests.deleteByRoom(roomId);
    }

    @Override
    public List<PendingApplicant> listPending(String roomId) {
        return requests.selectPendingApplicants(roomId).stream().map(RoomConverter::toDomain).toList();
    }

    @Override
    public List<JoinRequest> findByUser(String userId) {
        return requests.selectByUser(userId).stream().map(RoomConverter::toDomain).toList();
    }
}

package com.howtosay.business.modules.room.domain.repository;

import com.howtosay.business.modules.room.domain.entity.JoinRequest;
import com.howtosay.business.modules.room.domain.entity.PendingApplicant;
import com.howtosay.business.modules.room.enums.RequestStatusEnum;
import java.util.List;
import java.util.Optional;

public interface JoinRequestRepository {
    Optional<JoinRequest> findPending(String roomId, String userId);
    Optional<JoinRequest> findById(String requestId);
    void insert(JoinRequest request);
    boolean updatePendingStatus(String requestId, RequestStatusEnum status);
    void closePending(String roomId, String userId);
    void deleteByRoom(String roomId);
    List<PendingApplicant> listPending(String roomId);
    List<JoinRequest> findByUser(String userId);
}

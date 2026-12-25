package com.howtosay.business.modules.room.app.query;

import com.howtosay.business.modules.room.dto.query.RoomQuery;
import com.howtosay.business.modules.room.dto.view.*;
import java.util.List;

public interface RoomQueryService {
    RoomView getRoom(RoomQuery query);
    DirectoryView myRooms(String userId);
    List<MemberView> listMembers(RoomQuery query);
    List<ApplicantView> listRequests(RoomQuery query);
    FeedView listEvents(RoomQuery query, long after);
}

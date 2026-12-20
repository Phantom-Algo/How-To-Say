package com.howtosay.business.modules.round.infrastructure.mapper;

import com.howtosay.business.modules.round.infrastructure.dataobject.AnswerReuseDO;
import com.howtosay.business.modules.round.infrastructure.dataobject.RoundDO;
import com.howtosay.business.modules.round.infrastructure.dataobject.RoundMemberDO;
import java.time.LocalDateTime;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface RoundCommandMapper {
    @Select("SELECT * FROM rounds WHERE id = #{roundId} AND room_id = #{roomId} FOR UPDATE")
    RoundDO selectForUpdate(@Param("roomId") String roomId, @Param("roundId") String roundId);

    @Insert("INSERT INTO rounds(id, room_id, number, phase, goal, config_json, prompt_rev, notice_rev, "
            + "eligible_count, deadline_at) VALUES(#{id}, #{roomId}, #{number}, 'COLLECTING', #{goal}, "
            + "#{configJson}, #{promptRev}, #{noticeRev}, #{eligibleCount}, #{deadlineAt})")
    int insertRound(RoundDO row);

    @Update("UPDATE rounds SET phase = #{phase} WHERE id = #{roundId}")
    int updatePhase(@Param("roundId") String roundId, @Param("phase") String phase);

    @Update("UPDATE rounds SET phase = #{phase}, collection_closed_at = #{collectionClosedAt}, "
            + "active_job_id = #{activeJobId} WHERE id = #{roundId}")
    int updateClosed(@Param("roundId") String roundId, @Param("phase") String phase,
                     @Param("collectionClosedAt") LocalDateTime collectionClosedAt,
                     @Param("activeJobId") String activeJobId);

    @Update("UPDATE rounds SET phase = 'VOTING', deadline_at = #{deadlineAt} WHERE id = #{roundId}")
    int startVote(@Param("roundId") String roundId, @Param("deadlineAt") LocalDateTime deadlineAt);

    @Update("UPDATE rounds SET phase = 'CLOSED', closed_at = #{closedAt}, tally_json = #{tallyJson} "
            + "WHERE id = #{roundId}")
    int settleVote(@Param("roundId") String roundId, @Param("closedAt") LocalDateTime closedAt,
                   @Param("tallyJson") String tallyJson);

    @Update("UPDATE rounds SET phase = 'PUBLISHED', proposal_json = #{proposalJson}, active_job_id = NULL, "
            + "failure = NULL, can_retry = FALSE WHERE id = #{roundId}")
    int markPublished(@Param("roundId") String roundId, @Param("proposalJson") String proposalJson);

    @Update("UPDATE rounds SET phase = 'FAILED', failure = #{failure}, can_retry = #{canRetry}, active_job_id = NULL, "
            + "proposal_json = NULL, tally_json = NULL WHERE id = #{roundId}")
    int markFailed(@Param("roundId") String roundId, @Param("failure") String failure,
                   @Param("canRetry") boolean canRetry);

    @Update("UPDATE rounds SET phase = 'DECIDING', active_job_id = #{jobId}, failure = NULL, can_retry = FALSE, "
            + "proposal_json = NULL, tally_json = NULL, closed_at = NULL WHERE id = #{roundId}")
    int startRetry(@Param("roundId") String roundId, @Param("jobId") String jobId);

    @Insert("INSERT INTO round_members(round_id, user_id, membership_epoch, submitted, voted) "
            + "SELECT #{roundId}, user_id, membership_epoch, FALSE, FALSE FROM room_members "
            + "WHERE room_id = #{roomId} AND left_at IS NULL")
    int freezeMembers(@Param("roundId") String roundId, @Param("roomId") String roomId);

    @Select("SELECT COUNT(*) FROM round_members WHERE round_id = #{roundId} AND submitted = TRUE")
    int countSubmitted(@Param("roundId") String roundId);

    @Select("SELECT * FROM round_members WHERE round_id = #{roundId} AND user_id = #{userId}")
    RoundMemberDO selectMember(@Param("roundId") String roundId, @Param("userId") String userId);

    @Update("UPDATE round_members SET submitted = TRUE WHERE round_id = #{roundId} AND user_id = #{userId} "
            + "AND membership_epoch = #{membershipEpoch} AND submitted = FALSE")
    int markSubmitted(@Param("roundId") String roundId, @Param("userId") String userId,
                      @Param("membershipEpoch") long membershipEpoch);

    @Update("UPDATE round_members SET voted = TRUE WHERE round_id = #{roundId} AND user_id = #{userId} "
            + "AND membership_epoch = #{membershipEpoch} AND voted = FALSE")
    int markVoted(@Param("roundId") String roundId, @Param("userId") String userId,
                  @Param("membershipEpoch") long membershipEpoch);

    @Insert("INSERT INTO ballots(id, round_id, choice) VALUES(#{id}, #{roundId}, #{choice})")
    int insertBallot(@Param("id") String id, @Param("roundId") String roundId, @Param("choice") String choice);

    @Select("SELECT COUNT(*) FROM ballots WHERE round_id = #{roundId} AND choice = #{choice}")
    int countBallot(@Param("roundId") String roundId, @Param("choice") String choice);

    @Delete("DELETE FROM ballots WHERE round_id = #{roundId}")
    int deleteBallots(@Param("roundId") String roundId);

    @Insert("INSERT INTO answers(id, round_id, entries_json) VALUES(#{id}, #{roundId}, #{entriesJson})")
    int insertAnswer(@Param("id") String id, @Param("roundId") String roundId,
                     @Param("entriesJson") String entriesJson);

    @Select("SELECT entries_json FROM answers WHERE round_id = #{roundId} ORDER BY id")
    java.util.List<String> selectAnswerEntries(@Param("roundId") String roundId);

    @Delete("DELETE FROM answers WHERE round_id = #{roundId}")
    int deleteAnswers(@Param("roundId") String roundId);

    @Insert("INSERT INTO answer_reuse(room_id, user_id, membership_epoch, source_round_id, ciphertext) "
            + "VALUES(#{roomId}, #{userId}, #{membershipEpoch}, #{sourceRoundId}, #{ciphertext})")
    int insertReuse(@Param("roomId") String roomId, @Param("userId") String userId,
                    @Param("membershipEpoch") long membershipEpoch,
                    @Param("sourceRoundId") String sourceRoundId, @Param("ciphertext") byte[] ciphertext);

    @Select("SELECT ciphertext FROM answer_reuse WHERE room_id = #{roomId} AND user_id = #{userId} "
            + "AND membership_epoch = #{membershipEpoch} AND source_round_id = #{sourceRoundId}")
    AnswerReuseDO selectReuseCiphertext(@Param("roomId") String roomId, @Param("userId") String userId,
                                        @Param("membershipEpoch") long membershipEpoch,
                                        @Param("sourceRoundId") String sourceRoundId);

    @Delete("DELETE FROM answer_reuse WHERE room_id = #{roomId} AND user_id = #{userId} "
            + "AND membership_epoch = #{membershipEpoch} AND source_round_id <> #{keepRoundId}")
    int deletePreviousReuseForUser(@Param("roomId") String roomId, @Param("userId") String userId,
                                   @Param("membershipEpoch") long membershipEpoch,
                                   @Param("keepRoundId") String keepRoundId);

    @Delete("DELETE FROM answer_reuse WHERE room_id = #{roomId} AND source_round_id <> #{keepRoundId}")
    int deletePreviousReuseForRoom(@Param("roomId") String roomId, @Param("keepRoundId") String keepRoundId);
}

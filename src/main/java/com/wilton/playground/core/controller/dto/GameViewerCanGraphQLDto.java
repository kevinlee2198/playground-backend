package com.wilton.playground.core.controller.dto;

import com.wilton.playground.common.shared.GameStatus;

/**
 * Identity equality on purpose: the batch loader keys results by {@link GameGraphQLDto} and a value-equal cached
 * instance would serve stale capabilities on later {@code gameEvents} pushes. {@code gameId}, {@code leagueId},
 * {@code groupId}, {@code gameStatus} and {@code readable} are Java-only carriers for the league capability flags
 * and are not in the schema.
 */
public class GameViewerCanGraphQLDto {
    private Long gameId;
    private Long leagueId;
    private Long groupId;
    private GameStatus gameStatus;
    private boolean readable;
    private boolean update;
    private boolean delete;
    private boolean start;
    private boolean end;
    private boolean cancel;
    private boolean finalizeResults;
    private boolean unfinalizeResults;
    private boolean manageEditors;
    private boolean invite;
    private boolean enterStats;
    private boolean enterOwnStats;
    private boolean join;
    private boolean leave;
    private boolean addParticipants;
    private boolean addMedia;
    private boolean moderateMedia;

    public Long getGameId() {
        return gameId;
    }

    public void setGameId(Long gameId) {
        this.gameId = gameId;
    }

    public Long getLeagueId() {
        return leagueId;
    }

    public void setLeagueId(Long leagueId) {
        this.leagueId = leagueId;
    }

    public Long getGroupId() {
        return groupId;
    }

    public void setGroupId(Long groupId) {
        this.groupId = groupId;
    }

    public GameStatus getGameStatus() {
        return gameStatus;
    }

    public void setGameStatus(GameStatus gameStatus) {
        this.gameStatus = gameStatus;
    }

    public boolean isReadable() {
        return readable;
    }

    public void setReadable(boolean readable) {
        this.readable = readable;
    }

    public boolean isUpdate() {
        return update;
    }

    public void setUpdate(boolean update) {
        this.update = update;
    }

    public boolean isDelete() {
        return delete;
    }

    public void setDelete(boolean delete) {
        this.delete = delete;
    }

    public boolean isStart() {
        return start;
    }

    public void setStart(boolean start) {
        this.start = start;
    }

    public boolean isEnd() {
        return end;
    }

    public void setEnd(boolean end) {
        this.end = end;
    }

    public boolean isCancel() {
        return cancel;
    }

    public void setCancel(boolean cancel) {
        this.cancel = cancel;
    }

    public boolean isFinalizeResults() {
        return finalizeResults;
    }

    public void setFinalizeResults(boolean finalizeResults) {
        this.finalizeResults = finalizeResults;
    }

    public boolean isUnfinalizeResults() {
        return unfinalizeResults;
    }

    public void setUnfinalizeResults(boolean unfinalizeResults) {
        this.unfinalizeResults = unfinalizeResults;
    }

    public boolean isManageEditors() {
        return manageEditors;
    }

    public void setManageEditors(boolean manageEditors) {
        this.manageEditors = manageEditors;
    }

    public boolean isInvite() {
        return invite;
    }

    public void setInvite(boolean invite) {
        this.invite = invite;
    }

    public boolean isEnterStats() {
        return enterStats;
    }

    public void setEnterStats(boolean enterStats) {
        this.enterStats = enterStats;
    }

    public boolean isEnterOwnStats() {
        return enterOwnStats;
    }

    public void setEnterOwnStats(boolean enterOwnStats) {
        this.enterOwnStats = enterOwnStats;
    }

    public boolean isJoin() {
        return join;
    }

    public void setJoin(boolean join) {
        this.join = join;
    }

    public boolean isLeave() {
        return leave;
    }

    public void setLeave(boolean leave) {
        this.leave = leave;
    }

    public boolean isAddParticipants() {
        return addParticipants;
    }

    public void setAddParticipants(boolean addParticipants) {
        this.addParticipants = addParticipants;
    }

    public boolean isAddMedia() {
        return addMedia;
    }

    public void setAddMedia(boolean addMedia) {
        this.addMedia = addMedia;
    }

    public boolean isModerateMedia() {
        return moderateMedia;
    }

    public void setModerateMedia(boolean moderateMedia) {
        this.moderateMedia = moderateMedia;
    }
}

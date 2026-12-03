package com.dongleme.backend.service;

import com.dongleme.backend.common.ApiException;
import com.dongleme.backend.dto.AdminGroupDetailRow;
import com.dongleme.backend.dto.AdminGroupDetailView;
import com.dongleme.backend.dto.GroupMemberRow;
import com.dongleme.backend.dto.GroupView;
import com.dongleme.backend.entity.SportGroup;
import com.dongleme.backend.mapper.GroupMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class GroupServiceTest {

    private static final String USER_ID = "user-1";

    @Mock
    private GroupMapper groupMapper;

    private GroupService service;

    @BeforeEach
    void setUp() {
        service = new GroupService(groupMapper);
    }

    @Test
    @DisplayName("创建班级会生成邀请码并把创建者加入小组")
    void createGroupAddsOwnerAsMember() {
        when(groupMapper.selectByCode(anyString())).thenReturn(null);
        when(groupMapper.selectMemberRank(anyString(), any())).thenReturn(List.of(
                member("user-1", "小明", 0),
                member("user-2", "小红", 120)));

        GroupView view = service.create(USER_ID, " 22软件1班 ");

        ArgumentCaptor<SportGroup> captor = ArgumentCaptor.forClass(SportGroup.class);
        verify(groupMapper).insertGroup(captor.capture());
        verify(groupMapper).insertMember(captor.getValue().getId(), USER_ID);
        assertThat(captor.getValue().getName()).isEqualTo("22软件1班");
        assertThat(captor.getValue().getInviteCode()).hasSize(6);
        assertThat(captor.getValue().getOwnerId()).isEqualTo(USER_ID);
        assertThat(view.inGroup()).isTrue();
        assertThat(view.name()).isEqualTo("22软件1班");
        assertThat(view.memberCount()).isEqualTo(2);
        assertThat(view.myRank()).isEqualTo(2);
    }

    @Test
    @DisplayName("邀请码不存在时加入失败")
    void joinWithUnknownCodeFails() {
        when(groupMapper.selectByCode("ABC123")).thenReturn(null);

        assertThatThrownBy(() -> service.join(USER_ID, "abc123"))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("邀请码");
        verify(groupMapper, never()).insertMember(anyString(), anyString());
    }

    @Test
    @DisplayName("创建者退出时解散小组，普通成员退出只移除自己")
    void leaveHandlesOwnerAndMember() {
        SportGroup owned = group("g-1", USER_ID, "LEAD01");
        when(groupMapper.selectByMember(USER_ID)).thenReturn(owned);
        service.leave(USER_ID);
        verify(groupMapper).deleteMember("g-1", USER_ID);
        verify(groupMapper).deleteGroup("g-1");

        SportGroup joined = group("g-2", "owner-2", "JOIN02");
        when(groupMapper.selectByMember(USER_ID)).thenReturn(joined);
        service.leave(USER_ID);
        verify(groupMapper).deleteMember("g-2", USER_ID);
        verify(groupMapper, never()).deleteGroup("g-2");
    }

    @Test
    @DisplayName("我的小组返回组内周榜和我的名次")
    void mineReturnsMemberRankAndMyPosition() {
        SportGroup group = group("g-1", "owner-2", "LEAD01");
        when(groupMapper.selectByMember(USER_ID)).thenReturn(group);
        when(groupMapper.selectMemberRank(eq("g-1"), any())).thenReturn(List.of(
                member("user-2", "小红", 200),
                member(USER_ID, "小明", 120)));

        GroupView view = service.mine(USER_ID);

        assertThat(view.inGroup()).isTrue();
        assertThat(view.inviteCode()).isEqualTo("LEAD01");
        assertThat(view.members()).hasSize(2);
        assertThat(view.myRank()).isEqualTo(2);
        assertThat(view.myMinutes()).isEqualTo(120);
    }

    @Test
    @DisplayName("后台小组详情返回成员明细并标记创建者")
    void adminGroupDetailReturnsMembers() {
        AdminGroupDetailRow group = new AdminGroupDetailRow();
        group.setId("g-1");
        group.setName("22软件1班");
        group.setInviteCode("LEAD01");
        group.setOwnerId("user-1");
        group.setOwnerNickname("小明");
        group.setMemberCount(2);
        group.setWeekMinutes(220L);
        when(groupMapper.selectAdminGroup(eq("g-1"), any())).thenReturn(group);
        when(groupMapper.selectAdminGroupMembers(eq("g-1"), any())).thenReturn(List.of(
                member("user-1", "小明", 160),
                member("user-2", "小峰", 60)));

        AdminGroupDetailView view = service.adminGroupDetail("g-1");

        assertThat(view.name()).isEqualTo("22软件1班");
        assertThat(view.members()).hasSize(2);
        assertThat(view.members().get(0).owner()).isTrue();
        assertThat(view.members().get(0).minutes()).isEqualTo(160);
        assertThat(view.members().get(1).owner()).isFalse();
    }

    @Test
    @DisplayName("创建者可以移出成员，普通成员不能移出他人")
    void onlyOwnerCanKickMember() {
        SportGroup owned = group("g-1", USER_ID, "LEAD01");
        when(groupMapper.selectByMember(USER_ID)).thenReturn(owned);
        when(groupMapper.deleteMember("g-1", "user-2")).thenReturn(1);
        when(groupMapper.selectMemberRank(eq("g-1"), any())).thenReturn(List.of(
                member(USER_ID, "小明", 160)));

        GroupView view = service.kick(USER_ID, "user-2");

        assertThat(view.members()).hasSize(1);
        verify(groupMapper).deleteMember("g-1", "user-2");

        SportGroup otherOwner = group("g-2", "owner-2", "JOIN02");
        when(groupMapper.selectByMember(USER_ID)).thenReturn(otherOwner);
        assertThatThrownBy(() -> service.kick(USER_ID, "user-3"))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("创建者");
    }

    private static SportGroup group(String id, String ownerId, String code) {
        SportGroup group = new SportGroup();
        group.setId(id);
        group.setName("22软件1班");
        group.setOwnerId(ownerId);
        group.setInviteCode(code);
        return group;
    }

    private static GroupMemberRow member(String userId, String nickname, long minutes) {
        GroupMemberRow row = new GroupMemberRow();
        row.setUserId(userId);
        row.setNickname(nickname);
        row.setWeeklyMinutes(minutes);
        return row;
    }
}

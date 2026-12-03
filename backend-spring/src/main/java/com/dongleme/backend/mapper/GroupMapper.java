package com.dongleme.backend.mapper;

import com.dongleme.backend.dto.AdminGroupDetailRow;
import com.dongleme.backend.dto.AdminGroupRow;
import com.dongleme.backend.dto.GroupMemberRow;
import com.dongleme.backend.entity.SportGroup;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDate;
import java.util.List;

@Mapper
public interface GroupMapper {

    @Insert("insert into sport_groups (id, name, invite_code, owner_id) "
            + "values (#{id}, #{name}, #{inviteCode}, #{ownerId})")
    int insertGroup(SportGroup group);

    @Insert("insert into group_members (group_id, user_id) values (#{groupId}, #{userId})")
    int insertMember(@Param("groupId") String groupId, @Param("userId") String userId);

    @Select("select g.* from sport_groups g "
            + "join group_members m on m.group_id = g.id "
            + "where m.user_id = #{userId} limit 1")
    SportGroup selectByMember(@Param("userId") String userId);

    @Select("select * from sport_groups where invite_code = #{inviteCode} limit 1")
    SportGroup selectByCode(@Param("inviteCode") String inviteCode);

    @Delete("delete from group_members where group_id = #{groupId} and user_id = #{userId}")
    int deleteMember(@Param("groupId") String groupId, @Param("userId") String userId);

    @Delete("delete from sport_groups where id = #{groupId}")
    int deleteGroup(@Param("groupId") String groupId);

    /** 组内成员周榜：没有记录的人也要显示 0 分钟 */
    @Select("select m.user_id as user_id, u.nickname, u.gender, "
            + "cast(coalesce(sum(d.day_minutes), 0) as signed) as weekly_minutes "
            + "from group_members m "
            + "join users u on u.id = m.user_id "
            + "left join (" + RecordMetrics.EFFECTIVE_DAY_MINUTES_SQL + ") d "
            + "on d.user_id = u.id and d.date >= #{weekStart} "
            + "where m.group_id = #{groupId} "
            + "group by m.user_id, u.nickname, u.gender "
            + "order by weekly_minutes desc, u.nickname asc")
    List<GroupMemberRow> selectMemberRank(
            @Param("groupId") String groupId,
            @Param("weekStart") LocalDate weekStart);

    /** 管理后台：小组列表与本组成员本周合计分钟，可按名称/邀请码搜索 */
    @Select("<script>"
            + "select g.id, g.name, g.invite_code, "
            + "count(distinct m.user_id) as member_count, "
            + "cast(coalesce(sum(d.day_minutes), 0) as signed) as week_minutes "
            + "from sport_groups g "
            + "left join group_members m on m.group_id = g.id "
            + "left join (" + RecordMetrics.EFFECTIVE_DAY_MINUTES_SQL + ") d "
            + "on d.user_id = m.user_id and d.date &gt;= #{weekStart} "
            + "<where>"
            + "<if test=\"query != null and query != ''\">"
            + "(g.name like concat('%', #{query}, '%') or g.invite_code = upper(#{query}))"
            + "</if>"
            + "</where>"
            + "group by g.id, g.name, g.invite_code "
            + "order by week_minutes desc, g.created_at desc"
            + "</script>")
    List<AdminGroupRow> selectAdminGroups(
            @Param("weekStart") LocalDate weekStart,
            @Param("query") String query);

    @Select("select g.id, g.name, g.invite_code, g.owner_id, u.nickname as owner_nickname, "
            + "g.created_at, count(distinct m.user_id) as member_count, "
            + "cast(coalesce(sum(d.day_minutes), 0) as signed) as week_minutes "
            + "from sport_groups g "
            + "join users u on u.id = g.owner_id "
            + "left join group_members m on m.group_id = g.id "
            + "left join (" + RecordMetrics.EFFECTIVE_DAY_MINUTES_SQL + ") d "
            + "on d.user_id = m.user_id and d.date >= #{weekStart} "
            + "where g.id = #{groupId} "
            + "group by g.id, g.name, g.invite_code, g.owner_id, u.nickname, g.created_at")
    AdminGroupDetailRow selectAdminGroup(
            @Param("groupId") String groupId,
            @Param("weekStart") LocalDate weekStart);

    @Select("select m.user_id as user_id, u.nickname, u.gender, m.joined_at, "
            + "cast(coalesce(sum(d.day_minutes), 0) as signed) as weekly_minutes "
            + "from group_members m "
            + "join users u on u.id = m.user_id "
            + "left join (" + RecordMetrics.EFFECTIVE_DAY_MINUTES_SQL + ") d "
            + "on d.user_id = u.id and d.date >= #{weekStart} "
            + "where m.group_id = #{groupId} "
            + "group by m.user_id, u.nickname, u.gender, m.joined_at "
            + "order by weekly_minutes desc, u.nickname asc")
    List<GroupMemberRow> selectAdminGroupMembers(
            @Param("groupId") String groupId,
            @Param("weekStart") LocalDate weekStart);
}

package com.tianji.learning.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.metadata.OrderItem;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.tianji.api.cache.CategoryCache;
import com.tianji.api.client.course.CatalogueClient;
import com.tianji.api.client.course.CourseClient;
import com.tianji.api.client.search.SearchClient;
import com.tianji.api.client.user.UserClient;
import com.tianji.api.dto.course.CataSimpleInfoDTO;
import com.tianji.api.dto.course.CourseFullInfoDTO;
import com.tianji.api.dto.course.CourseSimpleInfoDTO;
import com.tianji.api.dto.user.UserDTO;
import com.tianji.common.autoconfigure.mq.RabbitMqHelper;
import com.tianji.common.constants.Constant;
import com.tianji.common.constants.MqConstants;
import com.tianji.common.domain.dto.PageDTO;
import com.tianji.common.exceptions.BadRequestException;
import com.tianji.common.utils.*;
import com.tianji.learning.domain.dto.NoteFormDTO;
import com.tianji.learning.domain.po.Note;
import com.tianji.learning.domain.query.NoteAdminPageQuery;
import com.tianji.learning.domain.query.NotePageQuery;
import com.tianji.learning.domain.vo.NoteAdminDetailVO;
import com.tianji.learning.domain.vo.NoteAdminVO;
import com.tianji.learning.domain.vo.NoteVO;
import com.tianji.learning.mapper.NoteMapper;
import com.tianji.learning.service.INoteService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * <p>
 * 学习笔记表 服务实现类
 * </p>
 *
 * @author yanhui
 */
@Service
@RequiredArgsConstructor
public class NoteServiceImpl extends ServiceImpl<NoteMapper, Note> implements INoteService {

    private final RabbitMqHelper mqHelper;
    private final UserClient userClient;
    private final SearchClient searchClient;
    private final CourseClient courseClient;
    private final CatalogueClient catalogueClient;
    private final CategoryCache categoryCache;

    @Override
    public void saveNote(NoteFormDTO dto) {
        //1.转换po
        Note note = BeanUtils.copyBean(dto, Note.class);
        //2.组装数据
        Long userId = UserContext.getUser();
        note.setUserId(userId);
        note.setAuthorId(userId);
        //3.插入数据库
        save(note);
        //4.发送mq消息积分
        mqHelper.send(
                MqConstants.Exchange.LEARNING_EXCHANGE,
                MqConstants.Key.WRITE_NOTE,
                userId
        );
    }

    @Override
    public void gatherNote(Long id) {
        //1.获取当前用户
        Long userId = UserContext.getUser();
        //2.根据笔记id查询学习笔记
        Note note = getById(id);
        if (note == null) {
            throw new BadRequestException("笔记不存在");
        }
        note.setUserId(userId);
        note.setId(null);
        note.setIsGathered(true);
        note.setIsPrivate(true);
        note.setGatheredNoteId(note.getId());
        //3.插入数据库
        save(note);
        //4.发送数据库
        mqHelper.send(
                MqConstants.Exchange.LEARNING_EXCHANGE,
                MqConstants.Key.NOTE_GATHERED,
                userId
        );
    }

    @Override
    public void cancelGatherNote(Long id) {
        //1.根据被收藏的id和用户id删除笔记
        Long userId = UserContext.getUser();
        remove(new LambdaQueryWrapper<Note>()
                .eq(Note::getUserId, userId)
                .eq(Note::getGatheredNoteId, id)
        );
    }

    @Override
    public void updateNote(NoteFormDTO dto) {
        //1.根据笔记id查询笔记
        Note note = getById(dto.getId());
        if (note == null) {
            throw new BadRequestException("笔记不存在");
        }
        //2.笔记必须得是自己的和自己采集的
        Long userId = UserContext.getUser();
        if (note.getUserId().equals(userId)) {
            throw new BadRequestException("笔记不属于当前用户");
        }
        Note n = new Note();
        n.setId(dto.getId());
        //3.判断笔记是否能够公开
        if (dto.getIsPrivate() != null) {
            n.setIsPrivate(note.getIsGathered() || dto.getIsPrivate());
        }
        n.setContent(dto.getContent());
        updateById(n);

    }

    @Override
    public void deleteNote(Long id) {
        //1.获取当前用户
        Long userId = UserContext.getUser();
        //2.根据id查询笔记
        Note note = getById(id);
        // 3.必须是自己的笔记才能删除
        AssertUtils.equals(userId, note.getUserId(), "无权删除他人笔记");
        //4.删除笔记
        removeById(id);
    }

    @Override
    @SuppressWarnings("all")
    public PageDTO<NoteVO> queryNotePage(NotePageQuery query) {
        //1.校验查询条件
        Long courseId = query.getCourseId();
        Long sectionId = query.getSectionId();
        if (courseId == null && sectionId == null) {
            throw new BadRequestException("课程id和小节id不能同时为空");
        }
        //2.分页条件

        Page<Note> p = new Page<>(query.getPageNo(), query.getPageSize());
        //3. 获取当前用户
        Long userId = UserContext.getUser();
        //4.查询分页数据
        Page<Note> page = query.getOnlyMine() ?
                lambdaQuery()
                        .eq(Note::getUserId, userId)
                        .eq(Note::getHidden,false)
                        .eq(courseId != null, Note::getCourseId, courseId)
                        .eq(sectionId != null, Note::getSectionId, sectionId)
                        .orderByAsc(sectionId != null,Note::getNoteMoment)
                        .orderByDesc(sectionId == null,Note::getId)
                        .page(p)
                : baseMapper.queryNotePageBySectionId(p, courseId, sectionId);
        return parseNotePages(page) ;
    }

    @Override
    public void updateHidden(Long id, Boolean hidden) {
        Note n = new Note();
        n.setHidden(hidden);
        n.setId(id);
        updateById(n);
    }

    @Override
    public PageDTO<NoteAdminVO> queryNotePageForAdmin(NoteAdminPageQuery query) {
        //1.分页条件
        Page<Note> notePage = new Page<>(query.getPageNo(), query.getPageSize());
        //2.课程名称
        List<Long> courseIds = null;
        if (StringUtils.isNotBlank(query.getName())){
            //2.1.根据课程名称查询课程id
            courseIds = searchClient.queryCoursesIdByName(query.getName());
            //2.2.判断
            if (CollUtils.isEmpty(courseIds)){
                return PageDTO.empty(notePage);
            }
        }
        //3.排序条件
        if (StringUtils.isNotBlank(query.getSortBy())){
            notePage.addOrder(new OrderItem(query.getSortBy(), query.getIsAsc()));
        }else {
            notePage.addOrder(new OrderItem(Constant.DATA_FIELD_NAME_CREATE_TIME, false));
        }
        //4.搜索条件
        LocalDateTime beginTime = query.getBeginTime();
        LocalDateTime endTime = query.getEndTime();
        QueryWrapper<Note> wrapper = new QueryWrapper<>();
        wrapper.lambda()
                .in(CollUtils.isNotEmpty(courseIds), Note::getCourseId, courseIds)
                .eq(query.getHidden() != null, Note::getHidden, query.getHidden())
                .ge(beginTime != null, Note::getCreateTime, beginTime)
                .le(endTime != null, Note::getCreateTime, endTime);
        //5.分页查询
        Page<Note> page = baseMapper.queryNotePage(notePage, wrapper);
        List<Note> records = page.getRecords();
        if (CollUtils.isEmpty(records)) return PageDTO.empty(page);
        //6.数据处理
        //课程id
        Set<Long> cIds = new HashSet<>();
        //章节id
        Set<Long> sIds = new HashSet<>();
        //用户id
        Set<Long> uIds = new HashSet<>();
        for (Note r : records) {
            cIds.add(r.getCourseId());
            if (r.getSectionId() != null) sIds.add(r.getSectionId());
            if (r.getChapterId() != null) sIds.add(r.getChapterId());
            uIds.add(r.getUserId());
        }
        //6.1.查询课程信息
        List<CourseSimpleInfoDTO> courseInfo = courseClient.getSimpleInfoList(cIds);
        if (CollUtils.isEmpty(courseInfo)) return PageDTO.empty(page);
        Map<Long, CourseSimpleInfoDTO> cmap = courseInfo.stream().collect(Collectors.toMap(CourseSimpleInfoDTO::getId, c -> c));
        //6.2查询章节信息
        List<CataSimpleInfoDTO> csInfo = catalogueClient.batchQueryCatalogue(sIds);
        if (CollUtils.isEmpty(csInfo)) return PageDTO.empty(page);
        Map<Long, CataSimpleInfoDTO> csmap = csInfo.stream().collect(Collectors.toMap(CataSimpleInfoDTO::getId, c -> c));
        //6.3查询用户信息
        List<UserDTO> userDTO = userClient.queryUserByIds(uIds);
        if (CollUtils.isEmpty(userDTO)) return PageDTO.empty(page);
        Map<Long, UserDTO> umap = userDTO.stream().collect(Collectors.toMap(UserDTO::getId, u -> u));
        //7.转换VO
        List<NoteAdminVO> list = new ArrayList<>();
        for (Note r : records) {
            NoteAdminVO vo = BeanUtils.copyBean(r, NoteAdminVO.class);
            vo.setCourseName(cmap.get(r.getCourseId()).getName());
            vo.setChapterName(csmap.get(r.getChapterId()).getName());
            vo.setSectionName(csmap.get(r.getSectionId()).getName());
            vo.setAuthorName(umap.get(r.getUserId()).getName());
            list.add(vo);
        }
        //8.返回结果
        return PageDTO.of(page, list);
    }

    @Override
    public NoteAdminDetailVO queryNoteDetailForAdmin(Long id) {
        //1.根据id查询笔记
        Note note = getById(id);
        AssertUtils.isNotNull(note, "笔记不存在");
        //2.转换VO
        NoteAdminDetailVO vo = BeanUtils.copyBean(note, NoteAdminDetailVO.class);
        //3.补充课程信息
        CourseFullInfoDTO cInfo = courseClient.getCourseInfoById(note.getCourseId(), false, false);
        if (cInfo != null) {
            vo.setCourseName(cInfo.getName());
            List<Long> cateIds = List.of(
                    cInfo.getFirstCateId(),
                    cInfo.getSecondCateId(),
                    cInfo.getThirdCateId());
            String categoryNames = categoryCache.getCategoryNames(cateIds);
            vo.setCategoryNames(categoryNames);
        }
        //4.补充章节信息
        List<CataSimpleInfoDTO> csInfo = catalogueClient.batchQueryCatalogue(List.of(note.getChapterId(), note.getSectionId()));
        if (CollUtils.isNotEmpty(csInfo) && csInfo.size() == 2){
            for (CataSimpleInfoDTO c : csInfo) {
                if (c.getId().equals(note.getChapterId())){
                    vo.setChapterName(c.getName());
                }else {
                    vo.setSectionName(c.getName());
                }
            }
        }
        //5.补充作者信息
        //5.1 查询采集过当前笔记的用户id
        Set<Long> uIds = baseMapper.queryNoteGathers(id);
        Long authorId = note.getAuthorId();
        uIds.add(authorId);
        //5.2 查询作者信息
        uIds.remove(0L);
        List<UserDTO> users = userClient.queryUserByIds(uIds);
        if (users != null && users.size() == uIds.size()){
            uIds.remove(authorId);
            users.stream().filter(u -> u.getId().equals(authorId)).findAny().ifPresent( u ->{
                vo.setAuthorName(u.getName());
                vo.setAuthorPhone(u.getCellPhone());
            });
            List<String> gathers = users.stream().filter(u -> !u.getId().equals(authorId))
                    .map(UserDTO::getName).collect(Collectors.toList());
            vo.setGathers(gathers);
        }
        return vo;

    }

    /**
     * 分页结果转 VO，批量补充作者信息
     */
    private PageDTO<NoteVO> parseNotePages(Page<Note> page) {
        List<Note> records = page.getRecords();
        if (CollUtils.isEmpty(records)){
            return PageDTO.empty(page);
        }
        //2.查询作者id
        Set<Long> authorIds = records.stream().map(Note::getUserId).collect(Collectors.toSet());
        //3.查询作者信息
        List<UserDTO> userDTO = userClient.queryUserByIds(authorIds);
        if (CollUtils.isEmpty(userDTO)){
            return PageDTO.empty(page);
        }
        Map<Long, UserDTO> umap = userDTO.stream().collect(Collectors.toMap(UserDTO::getId, u -> u));
        //4.转换VO
        List<NoteVO> list = new ArrayList<>();
        for (Note r : records) {
            NoteVO vo = BeanUtils.copyBean(r, NoteVO.class);
            //5.补充作者信息
            UserDTO dto = umap.get(r.getUserId());
            if (dto != null) {
                vo.setAuthorName(dto.getName());
                vo.setAuthorIcon(dto.getIcon());
            }
            vo.setIsGathered(BooleanUtils.isTrue(r.getIsGathered()));
            list.add(vo);
        }
        return PageDTO.of(page, list);
    }
}

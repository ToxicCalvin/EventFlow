package com.hmdp.service.impl;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.hmdp.dto.Result;
import com.hmdp.dto.ScrollResult;
import com.hmdp.dto.UserDTO;
import com.hmdp.entity.Blog;
import com.hmdp.entity.Follow;
import com.hmdp.entity.User;
import com.hmdp.mapper.BlogMapper;
import com.hmdp.service.IBlogService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hmdp.service.IFollowService;
import com.hmdp.service.IUserService;
import com.hmdp.utils.SystemConstants;
import com.hmdp.utils.UserHolder;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.Set;
import java.util.stream.Collectors;

import static com.hmdp.utils.RedisConstants.BLOG_LIKED_KEY;
import static com.hmdp.utils.RedisConstants.FEED_KEY;


@Service
public class BlogServiceImpl extends ServiceImpl<BlogMapper, Blog> implements IBlogService {

    @Resource
    private IUserService userService;

    @Resource
    private IFollowService followService;

    @Resource
    private StringRedisTemplate stringRedisTemplate;
    @Override
    public Result queryHotBlog(Integer current) {
        if (current < 1) {
            return Result.fail("页码必须大于 0");
        }
        Page<Blog> page = query()
                .orderByDesc("liked", "id")
                .page(new Page<>(current, SystemConstants.MAX_PAGE_SIZE, false));
        List<Blog> records = page.getRecords();
        populateBlogMetadata(records);
        return Result.ok(records);
    }

    @Override
    public Result updateLike(Long id){
        Long userId = UserHolder.getUser().getId();
        String key=BLOG_LIKED_KEY+id;
        Double score = stringRedisTemplate.opsForZSet().score(key, userId.toString());
        if(score==null) {
            boolean isSuccess = update().setSql("liked=liked+1").eq("id", id).update();
            if(isSuccess){
                stringRedisTemplate.opsForZSet().add(key,userId.toString(),System.currentTimeMillis());
            } else {
                return Result.fail("博客不存在或点赞失败");
            }
        }else {
            boolean isSuccess = update().setSql("liked=liked-1").eq("id", id).update();
            if(isSuccess) {
                stringRedisTemplate.opsForZSet().remove(key,userId.toString());
            } else {
                return Result.fail("博客不存在或取消点赞失败");
            }
        }
        return Result.ok();
    }

    @Override
    public Result queryBlogLikes(Long id) {
        String key=BLOG_LIKED_KEY+id;
        Set<String> top5 = stringRedisTemplate.opsForZSet().range(key, 0, 4);
        if(top5==null||top5.isEmpty()){
            return Result.ok(Collections.emptyList());
        }
        List<Long> ids = top5.stream().map(Long::valueOf).collect(Collectors.toList());
        String idStr = StrUtil.join(",",ids);
        List<UserDTO> userDTOS = userService.query()
                .in("id",ids).last("order by field(id,"+idStr+")").list()
                .stream()
                .map(user -> BeanUtil.copyProperties(user, UserDTO.class))
                .collect(Collectors.toList());
        return Result.ok(userDTOS);

    }

    @Override
    public Result saveBlog(Blog blog) {
        UserDTO user = UserHolder.getUser();
        blog.setUserId(user.getId());
        boolean isSuccess = save(blog);
        if(!isSuccess){
           return Result.fail("新增笔记失败");
        }
        List<Follow> follows = followService.query().eq("follow_user_id", user.getId()).list();
        long publishedAt = System.currentTimeMillis();
        byte[] blogId = stringRedisTemplate.getStringSerializer().serialize(blog.getId().toString());
        int batchSize = 500;
        for (int from = 0; from < follows.size(); from += batchSize) {
            List<Follow> batch = follows.subList(from, Math.min(from + batchSize, follows.size()));
            stringRedisTemplate.executePipelined((RedisCallback<Object>) connection -> {
                for (Follow follow : batch) {
                    byte[] key = stringRedisTemplate.getStringSerializer()
                            .serialize(FEED_KEY + follow.getUserId());
                    connection.zSetCommands().zAdd(key, publishedAt, blogId);
                }
                return null;
            });
        }
        return Result.ok(blog.getId());
    }

    @Override
    public Result quertBlogOfFollow(Long max, Integer offset) {
        if (max < 0 || offset < 0) {
            return Result.fail("关注动态游标无效");
        }
        Long userId = UserHolder.getUser().getId();
        String key=FEED_KEY+userId;
        Set<ZSetOperations.TypedTuple<String>> typedTuples = stringRedisTemplate.opsForZSet()
                .reverseRangeByScoreWithScores(key, 0, max, offset, 2);
        if(typedTuples==null||typedTuples.isEmpty()){
            return Result.ok();
        }
        List<Long> ids=new ArrayList<>(typedTuples.size());
        long minTime=0;
        int os=0;
        for (ZSetOperations.TypedTuple<String> typedTuple : typedTuples) {
            ids.add(Long.valueOf( typedTuple.getValue()));
            long time=typedTuple.getScore().longValue();
            if(time==minTime){
                os++;
            }else {
                minTime = time;
                os = 1;
            }

        }
        if (minTime == max) {
            os += offset;
        }
        String idStr = StrUtil.join(",", ids);
        List<Blog> blogs = query()
                .in("id", ids).last("order by field(id," + idStr + ")").list();

        populateBlogMetadata(blogs);
        ScrollResult scrollResult = new ScrollResult();
        scrollResult.setList(blogs);
        scrollResult.setOffset(os);
        scrollResult.setMinTime(minTime);
        return Result.ok(scrollResult);

    }

    @Override
    public Result  queryBlogById(Long id) {
        Blog blog = getById(id);
        if(blog==null){
            return Result.fail("博客不存在");
        }
        queryBlogUser(blog);
        isBlogLiked(blog);
        return Result.ok(blog);
    }

    private void isBlogLiked(Blog blog) {
        UserDTO user = UserHolder.getUser();
        if(user==null){
            return;
        }
        Long userId = user.getId();
        String key=BLOG_LIKED_KEY+blog.getId();
        Double score = stringRedisTemplate.opsForZSet().score(key, userId.toString());
        blog.setIsLike(score!=null);
    }

    private void queryBlogUser(Blog blog) {
        Long userId = blog.getUserId();
        User user = userService.getById(userId);
        applyAuthor(blog, user);
    }

    private void populateBlogMetadata(List<Blog> blogs) {
        if (blogs.isEmpty()) {
            return;
        }
        Set<Long> authorIds = blogs.stream().map(Blog::getUserId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, User> authors = authorIds.isEmpty() ? Collections.emptyMap()
                : userService.listByIds(authorIds).stream()
                    .collect(Collectors.toMap(User::getId, Function.identity()));
        blogs.forEach(blog -> applyAuthor(blog, authors.get(blog.getUserId())));

        UserDTO viewer = UserHolder.getUser();
        if (viewer == null) {
            return;
        }
        byte[] member = stringRedisTemplate.getStringSerializer().serialize(viewer.getId().toString());
        List<Object> scores = stringRedisTemplate.executePipelined((RedisCallback<Object>) connection -> {
            for (Blog blog : blogs) {
                byte[] key = stringRedisTemplate.getStringSerializer().serialize(BLOG_LIKED_KEY + blog.getId());
                connection.zSetCommands().zScore(key, member);
            }
            return null;
        });
        for (int i = 0; i < blogs.size(); i++) {
            blogs.get(i).setIsLike(scores.get(i) != null);
        }
    }

    private void applyAuthor(Blog blog, User author) {
        if (author != null) {
            blog.setName(author.getNickName());
            blog.setIcon(author.getIcon());
        }
    }

}

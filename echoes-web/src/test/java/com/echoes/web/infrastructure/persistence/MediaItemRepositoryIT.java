package com.echoes.web.infrastructure.persistence;

import com.echoes.web.domain.model.media.CapturedAtSource;
import com.echoes.web.domain.model.media.MediaItem;
import com.echoes.web.domain.model.media.MediaKind;
import com.echoes.web.domain.model.user.UserAccount;
import com.echoes.web.domain.model.user.UserRole;
import com.echoes.web.domain.repository.MediaItemRepository;
import com.echoes.web.domain.repository.UserAccountRepository;
import com.echoes.web.testsupport.DatabaseCleaner;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
class MediaItemRepositoryIT {

    @Autowired
    private MediaItemRepository mediaItemRepository;

    @Autowired
    private UserAccountRepository userAccountRepository;

    @Autowired
    private DatabaseCleaner databaseCleaner;

    private Long one;
    private Long two;

    @BeforeEach
    void setUp() {
        databaseCleaner.clean();
        // media_item.owner_id 有外键，先把两个用户建出来
        one = saveUser("owner_one");
        two = saveUser("owner_two");
    }

    private Long saveUser(String username) {
        UserAccount account = new UserAccount();
        account.setUsername(username);
        account.setPassword("encoded");
        account.setNickname(username);
        account.setRole(UserRole.USER);
        return userAccountRepository.save(account).getId();
    }

    private MediaItem save(Long ownerId, String hashSeed, String capturedAt) {
        MediaItem item = new MediaItem();
        item.setOwnerId(ownerId);
        item.setContentHash(hashSeed.repeat(64));
        item.setKind(MediaKind.IMAGE);
        item.setOriginalFilename(hashSeed + ".jpg");
        item.setContentType("image/jpeg");
        item.setFileSize(1024L);
        item.setWidth(100);
        item.setHeight(200);
        item.setCapturedAt(Instant.parse(capturedAt));
        item.setCapturedAtSource(CapturedAtSource.CLIENT);
        item.setStorageKey("originals/" + ownerId + "/x/y/" + hashSeed + ".jpg");
        item.setStorageProvider("local");
        item.setPosterKey(null);
        return mediaItemRepository.saveAndFlush(item);
    }

    @Test
    void 保存后应能按归属与哈希查出并自动填充审计字段() {
        MediaItem saved = save(one, "a", "2019-05-01T00:00:00Z");

        assertThat(saved.getId()).isNotNull();
        assertThat(saved.getCreatedAt()).isNotNull();
        assertThat(mediaItemRepository.findByOwnerIdAndContentHash(one, saved.getContentHash())).isPresent();
    }

    @Test
    void 同一用户重复入库同一哈希应被唯一约束挡住() {
        save(one, "a", "2019-05-01T00:00:00Z");

        assertThatThrownBy(() -> save(one, "a", "2020-05-01T00:00:00Z"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void 不同用户可以各自持有同一份内容() {
        save(one, "a", "2019-05-01T00:00:00Z");
        save(two, "a", "2019-05-01T00:00:00Z");

        assertThat(mediaItemRepository.findByOwnerIdAndContentHash(one, "a".repeat(64))).isPresent();
        assertThat(mediaItemRepository.findByOwnerIdAndContentHash(two, "a".repeat(64))).isPresent();
    }

    @Test
    void 首页应按拍摄时间倒序返回且不包含别人的内容() {
        save(one, "a", "2019-05-01T00:00:00Z");
        save(one, "b", "2026-01-01T00:00:00Z");
        save(one, "c", "2022-07-07T00:00:00Z");
        save(two, "d", "2026-08-08T00:00:00Z");

        List<MediaItem> page = mediaItemRepository.findFirstPage(one, null, 10);

        assertThat(page).extracting(MediaItem::getOriginalFilename)
                .containsExactly("b.jpg", "c.jpg", "a.jpg");
    }

    @Test
    void 游标之后应接着上一页继续返回() {
        save(one, "a", "2019-05-01T00:00:00Z");
        MediaItem anchor = save(one, "b", "2026-01-01T00:00:00Z");
        save(one, "c", "2022-07-07T00:00:00Z");

        List<MediaItem> next = mediaItemRepository.findAfterCursor(
                one, null, anchor.getCapturedAt(), anchor.getId(), 10);

        assertThat(next).extracting(MediaItem::getOriginalFilename).containsExactly("c.jpg", "a.jpg");
    }

    @Test
    void 拍摄时间相同的项应按id倒序稳定排列且游标不会漏项() {
        MediaItem first = save(one, "a", "2020-01-01T00:00:00Z");
        MediaItem second = save(one, "b", "2020-01-01T00:00:00Z");

        assertThat(mediaItemRepository.findFirstPage(one, null, 10))
                .extracting(MediaItem::getId)
                .containsExactly(second.getId(), first.getId());
        assertThat(mediaItemRepository.findAfterCursor(one, null, second.getCapturedAt(), second.getId(), 10))
                .extracting(MediaItem::getId)
                .containsExactly(first.getId());
    }

    @Test
    void 查已存在的哈希应只返回本人拥有的那些() {
        save(one, "a", "2019-05-01T00:00:00Z");
        save(two, "b", "2019-05-01T00:00:00Z");

        assertThat(mediaItemRepository.findExistingHashes(one, List.of("a".repeat(64), "b".repeat(64))))
                .containsExactly("a".repeat(64));
    }

    @Test
    void 按id取别人的内容应查不到() {
        MediaItem mine = save(one, "a", "2019-05-01T00:00:00Z");

        assertThat(mediaItemRepository.findByIdAndOwnerId(mine.getId(), one)).isPresent();
        assertThat(mediaItemRepository.findByIdAndOwnerId(mine.getId(), two)).isEmpty();
    }
}

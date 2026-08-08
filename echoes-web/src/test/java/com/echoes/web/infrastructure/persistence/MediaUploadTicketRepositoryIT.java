package com.echoes.web.infrastructure.persistence;

import com.echoes.web.domain.model.media.MediaUploadTicket;
import com.echoes.web.domain.model.media.ObjectPurpose;
import com.echoes.web.domain.model.media.UploadTicketStatus;
import com.echoes.web.domain.model.user.UserAccount;
import com.echoes.web.domain.model.user.UserRole;
import com.echoes.web.domain.repository.MediaUploadTicketRepository;
import com.echoes.web.domain.repository.UserAccountRepository;
import com.echoes.web.testsupport.DatabaseCleaner;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class MediaUploadTicketRepositoryIT {

    @Autowired
    private MediaUploadTicketRepository mediaUploadTicketRepository;

    @Autowired
    private UserAccountRepository userAccountRepository;

    @Autowired
    private DatabaseCleaner databaseCleaner;

    private Long ownerId;

    @BeforeEach
    void setUp() {
        databaseCleaner.clean();
        // media_upload_ticket.owner_id 有外键，先把用户建出来
        UserAccount account = new UserAccount();
        account.setUsername("ticket_owner");
        account.setPassword("encoded");
        account.setNickname("ticket_owner");
        account.setRole(UserRole.USER);
        ownerId = userAccountRepository.save(account).getId();
    }

    private MediaUploadTicket ticket(String storageProvider, String objectKey, UploadTicketStatus status,
                                     Instant expiresAt) {
        MediaUploadTicket ticket = new MediaUploadTicket();
        ticket.setOwnerId(ownerId);
        ticket.setStorageProvider(storageProvider);
        ticket.setObjectKey(objectKey);
        ticket.setContentHash("a".repeat(64));
        ticket.setPurpose(ObjectPurpose.ORIGINAL);
        ticket.setStatus(status);
        ticket.setExpiresAt(expiresAt);
        return ticket;
    }

    @Test
    void 保存后应能按存储与对象键查出() {
        MediaUploadTicket saved = mediaUploadTicketRepository.save(
                ticket("local", "originals/1/a.jpg", UploadTicketStatus.PENDING, Instant.now().plus(1, ChronoUnit.HOURS)));

        assertThat(saved.getId()).isNotNull();
        assertThat(mediaUploadTicketRepository.findByStorageProviderAndObjectKey("local", "originals/1/a.jpg"))
                .isPresent()
                .get()
                .extracting(MediaUploadTicket::getId)
                .isEqualTo(saved.getId());
    }

    @Test
    void 同一存储与对象键重复保存应走更新而不是插入第二行() {
        MediaUploadTicket first = mediaUploadTicketRepository.save(
                ticket("local", "originals/1/a.jpg", UploadTicketStatus.PENDING, Instant.now().plus(1, ChronoUnit.HOURS)));

        MediaUploadTicket resaved = mediaUploadTicketRepository
                .findByStorageProviderAndObjectKey("local", "originals/1/a.jpg")
                .orElseThrow();
        resaved.setStatus(UploadTicketStatus.COMMITTED);
        mediaUploadTicketRepository.save(resaved);

        MediaUploadTicket found = mediaUploadTicketRepository
                .findByStorageProviderAndObjectKey("local", "originals/1/a.jpg")
                .orElseThrow();
        assertThat(found.getId()).isEqualTo(first.getId());
        assertThat(found.getStatus()).isEqualTo(UploadTicketStatus.COMMITTED);
    }

    @Test
    void 孤儿查询只返回已过期的待提交票据() {
        Instant now = Instant.now();
        mediaUploadTicketRepository.save(
                ticket("local", "originals/1/expired-pending.jpg", UploadTicketStatus.PENDING, now.minus(1, ChronoUnit.HOURS)));
        mediaUploadTicketRepository.save(
                ticket("local", "originals/1/expired-committed.jpg", UploadTicketStatus.COMMITTED, now.minus(1, ChronoUnit.HOURS)));
        mediaUploadTicketRepository.save(
                ticket("local", "originals/1/not-expired.jpg", UploadTicketStatus.PENDING, now.plus(1, ChronoUnit.HOURS)));

        List<MediaUploadTicket> orphans = mediaUploadTicketRepository.findOrphans(now, 10);

        assertThat(orphans).extracting(MediaUploadTicket::getObjectKey)
                .containsExactly("originals/1/expired-pending.jpg");
    }

    @Test
    void 孤儿查询的limit应生效() {
        Instant now = Instant.now();
        for (int i = 0; i < 5; i++) {
            mediaUploadTicketRepository.save(
                    ticket("local", "originals/1/expired-" + i + ".jpg", UploadTicketStatus.PENDING,
                            now.minus(1, ChronoUnit.HOURS)));
        }

        List<MediaUploadTicket> orphans = mediaUploadTicketRepository.findOrphans(now, 2);

        assertThat(orphans).hasSize(2);
    }
}

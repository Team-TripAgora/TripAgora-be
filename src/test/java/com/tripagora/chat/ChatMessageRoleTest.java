package com.tripagora.chat;

import com.tripagora.chat.dto.request.ChatMessageRequest;
import com.tripagora.chat.service.ChatService;
import com.tripagora.support.IntegrationTest;
import com.tripagora.trip.entity.TripStatus;
import com.tripagora.user.entity.Role;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 채팅 메시지의 보낸 사람 역할은 enum 순서가 아니라 이름으로 저장된다 (Role 순서가 바뀌어도 과거 메시지의 역할이 바뀌지 않는다)
class ChatMessageRoleTest extends IntegrationTest {
    private static final long GUIDE = 1L;
    private static final long TRAVELER = 2L;
    private static final long TEMPLATE = 1L;
    private static final long TRIP = 1L;
    private static final long ROOM = 10L;

    @Autowired
    private ChatService chatService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        LocalDate today = today();
        fixture.guide(GUIDE);
        fixture.traveler(TRAVELER);
        fixture.template(TEMPLATE, GUIDE, 2);
        fixture.trip(TRIP, TEMPLATE, TripStatus.IN_PROGRESS, today.minusDays(1), today);
        fixture.room(ROOM, TRIP);
        fixture.participation(1L, TRIP, GUIDE, Role.GUIDE);
        fixture.participation(2L, TRIP, TRAVELER, Role.TRAVELER);
    }

    @Test
    @DisplayName("채팅을 보내면 보낸 사람 역할이 이름(GUIDE)으로 저장된다")
    void savesSenderRoleAsName() {
        chatService.processAndSaveMessage(GUIDE, ROOM, new ChatMessageRequest("안녕하세요"));

        String stored = jdbcTemplate.queryForObject("SELECT sender_role FROM chat_message WHERE sender_id = ?", String.class, GUIDE);
        assertThat(stored).isEqualTo("GUIDE");
    }

    @Test
    @DisplayName("이름으로 저장된 역할을 채팅 이력에서 그대로 읽는다")
    void readsSenderRoleFromName() throws Exception {
        fixture.chatMessage(ROOM, TRAVELER, Role.TRAVELER);

        mockMvc.perform(get("/api/rooms/" + ROOM + "/messages").header("Authorization", bearer(TRAVELER, Role.TRAVELER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.messages[0].senderRole").value("TRAVELER"));
    }
}

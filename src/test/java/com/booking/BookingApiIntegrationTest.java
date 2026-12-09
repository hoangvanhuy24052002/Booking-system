package com.booking;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.LongStream;

import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The HTTP API end to end: security rules, booking flow, admin rules. */
class BookingApiIntegrationTest extends IntegrationTestBase {

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private TestData data;

    // ---------- who can do what ----------

    @Test
    void anyoneCanBrowseMoviesAndSeatMaps() throws Exception {
        var showtime = data.showtime();
        mvc.perform(get("/api/movies")).andExpect(status().isOk());
        mvc.perform(get("/api/showtimes")).andExpect(status().isOk());
        mvc.perform(get("/api/showtimes/" + showtime.id()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.seats", hasSize(showtime.capacity())))
                .andExpect(jsonPath("$.seats[0].status").value("AVAILABLE"));
    }

    @Test
    void reservingNeedsAnAccount() throws Exception {
        var showtime = data.showtime();
        mvc.perform(post("/api/bookings").contentType(MediaType.APPLICATION_JSON)
                        .content(toJson(Map.of("showtimeId", showtime.id(), "seatIds", data.seatIds(showtime.id(), 1)))))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void regularUsersCannotUseAdminEndpoints() throws Exception {
        String token = register();
        mvc.perform(get("/api/admin/bookings").header("Authorization", bearer(token))).andExpect(status().isForbidden());
        mvc.perform(post("/api/admin/movies").header("Authorization", bearer(token))
                        .contentType(MediaType.APPLICATION_JSON).content(toJson(movieBody("Nope"))))
                .andExpect(status().isForbidden());
    }

    @Test
    void configuredAdminSignsInWithAdminRole() throws Exception {
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(toJson(Map.of("email", TestSecrets.ADMIN_EMAIL, "password", TestSecrets.ADMIN_PASSWORD))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.role").value("ADMIN"));
    }

    @Test
    void signingUpAlwaysGivesAPlainUser() throws Exception {
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(toJson(Map.of("email", uniqueEmail(), "password", "password123", "role", "ADMIN"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.user.role").value("USER"));
    }

    // ---------- booking flow ----------

    @Test
    void reserveSeeCancel_fullFlow() throws Exception {
        var showtime = data.showtime();
        List<Long> seats = data.seatIds(showtime.id(), 2);
        String alice = register();
        String bob = register();

        // Alice books two seats
        String created = mvc.perform(post("/api/bookings").header("Authorization", bearer(alice))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(toJson(Map.of("showtimeId", showtime.id(), "seatIds", seats))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.seats", contains("A1", "A2")))
                .andExpect(jsonPath("$.totalCents").value(2 * showtime.priceCents()))
                .andReturn().getResponse().getContentAsString();
        long bookingId = ((Number) JsonPath.read(created, "$.id")).longValue();

        // Alice sees them as hers, Bob sees them as taken
        mvc.perform(get("/api/showtimes/" + showtime.id()).header("Authorization", bearer(alice)))
                .andExpect(jsonPath("$.seats[0].status").value("MINE"));
        mvc.perform(get("/api/showtimes/" + showtime.id()).header("Authorization", bearer(bob)))
                .andExpect(jsonPath("$.seats[0].status").value("TAKEN"))
                .andExpect(jsonPath("$.showtime.seatsLeft").value(showtime.capacity() - 2));

        // Bob tries one of them: 409 that names the seat
        mvc.perform(post("/api/bookings").header("Authorization", bearer(bob))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(toJson(Map.of("showtimeId", showtime.id(), "seatIds", List.of(seats.get(1))))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.seats", contains("A2")))
                .andExpect(jsonPath("$.seatIds", hasSize(1)));

        // Bob can't cancel Alice's booking (and can't even tell it exists)
        mvc.perform(post("/api/bookings/" + bookingId + "/cancel").header("Authorization", bearer(bob)))
                .andExpect(status().isNotFound());

        // Alice's list, then she cancels
        mvc.perform(get("/api/bookings/mine").header("Authorization", bearer(alice)))
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].movieTitle").isNotEmpty());
        mvc.perform(post("/api/bookings/" + bookingId + "/cancel").header("Authorization", bearer(alice)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.seats", contains("A1", "A2")));
        mvc.perform(post("/api/bookings/" + bookingId + "/cancel").header("Authorization", bearer(alice)))
                .andExpect(status().isConflict());

        // The seats are back on sale, and Bob can have them now
        mvc.perform(post("/api/bookings").header("Authorization", bearer(bob))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(toJson(Map.of("showtimeId", showtime.id(), "seatIds", seats))))
                .andExpect(status().isCreated());
    }

    @Test
    void bookingValidation() throws Exception {
        var showtime = data.showtime();
        String token = register();
        // no seats
        book(token, showtime.id(), List.of()).andExpect(status().isBadRequest());
        // too many seats
        book(token, showtime.id(), LongStream.rangeClosed(1, 11).boxed().toList()).andExpect(status().isBadRequest());
        // a seat from another hall
        book(token, showtime.id(), List.of(999_999L)).andExpect(status().isBadRequest());
        // unknown showtime
        book(token, 999_999L, data.seatIds(showtime.id(), 1)).andExpect(status().isNotFound());
    }

    // ---------- admin ----------

    @Test
    void adminSchedulesShowtimes_andOverlapsAreRefused() throws Exception {
        String admin = adminToken();
        String movie = mvc.perform(post("/api/admin/movies").header("Authorization", bearer(admin))
                        .contentType(MediaType.APPLICATION_JSON).content(toJson(movieBody("Admin's pick"))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long movieId = ((Number) JsonPath.read(movie, "$.id")).longValue();
        long hallId = data.hall().getId();
        Instant start = data.nextFreeSlot();

        String created = mvc.perform(post("/api/admin/showtimes").header("Authorization", bearer(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(toJson(Map.of("movieId", movieId, "auditoriumId", hallId, "startsAt", start.toString(), "priceCents", 1300))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.endsAt").value(start.plus(120 + 15, ChronoUnit.MINUTES).toString()))
                .andReturn().getResponse().getContentAsString();
        long showtimeId = ((Number) JsonPath.read(created, "$.id")).longValue();

        // An hour later in the same hall overlaps the first one
        mvc.perform(post("/api/admin/showtimes").header("Authorization", bearer(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(toJson(Map.of("movieId", movieId, "auditoriumId", hallId,
                                "startsAt", start.plus(60, ChronoUnit.MINUTES).toString(), "priceCents", 1300))))
                .andExpect(status().isConflict());

        // The movie can't be deleted while it has showtimes
        mvc.perform(delete("/api/admin/movies/" + movieId).header("Authorization", bearer(admin)))
                .andExpect(status().isConflict());

        // A showtime with sold tickets can't be deleted; once cancelled, it can
        String user = register();
        String booking = book(user, showtimeId, data.seatIds(showtimeId, 1)).andReturn().getResponse().getContentAsString();
        long bookingId = ((Number) JsonPath.read(booking, "$.id")).longValue();
        mvc.perform(delete("/api/admin/showtimes/" + showtimeId).header("Authorization", bearer(admin)))
                .andExpect(status().isConflict());
        mvc.perform(post("/api/admin/bookings/" + bookingId + "/cancel").header("Authorization", bearer(admin)))
                .andExpect(status().isOk());
        mvc.perform(delete("/api/admin/showtimes/" + showtimeId).header("Authorization", bearer(admin)))
                .andExpect(status().isNoContent());
        mvc.perform(delete("/api/admin/movies/" + movieId).header("Authorization", bearer(admin)))
                .andExpect(status().isNoContent());
    }

    @Test
    void adminSeesEveryonesBookings() throws Exception {
        var showtime = data.showtime();
        String user = register();
        book(user, showtime.id(), data.seatIds(showtime.id(), 1)).andExpect(status().isCreated());

        mvc.perform(get("/api/admin/bookings").param("status", "CONFIRMED").header("Authorization", bearer(adminToken())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].status", everyItem(is("CONFIRMED"))))
                .andExpect(jsonPath("$[*].showtimeId", hasItem(showtime.id().intValue())));
    }

    // ---------- helpers ----------

    private ResultActions book(String token, Long showtimeId, List<Long> seatIds) throws Exception {
        return mvc.perform(post("/api/bookings").header("Authorization", bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content(toJson(Map.of("showtimeId", showtimeId, "seatIds", seatIds))));
    }

    private String register() throws Exception {
        String body = mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(toJson(Map.of("email", uniqueEmail(), "password", "password123"))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.accessToken");
    }

    private String adminToken() throws Exception {
        String body = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(toJson(Map.of("email", TestSecrets.ADMIN_EMAIL, "password", TestSecrets.ADMIN_PASSWORD))))
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.accessToken");
    }

    private static Map<String, Object> movieBody(String title) {
        return Map.of("title", title, "durationMinutes", 120, "genre", "Drama", "rating", "PG", "posterHue", 40);
    }

    private static String uniqueEmail() {
        return "user-" + UUID.randomUUID() + "@test.local";
    }

    private static String bearer(String token) {
        return "Bearer " + token;
    }

    private String toJson(Object value) throws Exception {
        return json.writeValueAsString(value);
    }
}

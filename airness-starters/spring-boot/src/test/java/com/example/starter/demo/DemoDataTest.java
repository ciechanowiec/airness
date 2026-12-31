package com.example.starter.demo;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.starter.Caller;
import com.example.starter.DatabaseTest;
import com.example.starter.identity.SignIns;
import com.example.starter.identity.UserProfile;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;

// The people of the demonstration have the addresses the realm gives them, so every test writes the same team,
// and the team is removed again after each, so the next test finds the database as the rest of the suite left it.
// Writing the team has the imaging server render every picture of it in each size and format, which takes a machine
// that is busy with other work longer than the timeout of an ordinary test.
@DatabaseTest
@Timeout(value = 3, unit = TimeUnit.MINUTES)
class DemoDataTest {

    private static final String PEOPLE = "SELECT COUNT(*) FROM app_user WHERE email = ANY (?)";

    private static final String UNBOUND = "SELECT COUNT(*) FROM app_user WHERE email = ANY (?) AND sub = ''";

    private static final String TASKS = """
        SELECT COUNT(*) FROM task JOIN app_user ON app_user.id = task.owner_id WHERE app_user.email = ANY (?)""";

    private static final String PORTRAITS = """
        SELECT COUNT(*) FROM user_portrait JOIN app_user ON app_user.id = user_portrait.user_id
        WHERE app_user.email = ANY (?)""";

    private static final String ATTACHMENTS = """
        SELECT COUNT(*) FROM task_attachment JOIN task ON task.id = task_attachment.task_id
        JOIN app_user ON app_user.id = task.owner_id WHERE app_user.email = ANY (?)""";

    private static final String TEAM = "(SELECT id FROM app_user WHERE email = ANY (?))";

    private final DemoLayer layer;

    private final SignIns signIns;

    private final JdbcTemplate database;

    DemoDataTest(DemoLayer layer, SignIns signIns, JdbcTemplate database) {
        this.layer = layer;
        this.signIns = signIns;
        this.database = database;
    }

    private static String[] team() {
        return DemoCast.PEOPLE.stream().map(DemoPerson::email).toArray(String[]::new);
    }

    @AfterEach
    void removeTheTeam() {
        this.database.update("DELETE FROM user_portrait WHERE user_id IN " + TEAM, (Object) team());
        this.database.update("DELETE FROM user_sign_in WHERE user_id IN " + TEAM, (Object) team());
        this.database.update("DELETE FROM task WHERE owner_id IN " + TEAM, (Object) team());
        this.database.update("DELETE FROM media_object WHERE created_by IN " + TEAM, (Object) team());
        this.database.update("DELETE FROM app_user WHERE email = ANY (?)", (Object) team());
    }

    private void written(boolean wanted) {
        new DemoData(this.layer, wanted).run(new DefaultApplicationArguments());
    }

    private long count(String query) {
        return Objects.requireNonNull(this.database.queryForObject(query, Long.class, (Object) team()));
    }

    @Test
    void writesTheTeamAndTheirTasksOnceWhateverTheRestarts() {
        this.written(true);
        this.written(true);
        long tasks = DemoCast.PEOPLE.stream().mapToLong(person -> person.tasks().size()).sum();
        assertAll(
            () -> assertEquals(DemoCast.PEOPLE.size(), this.count(PEOPLE)),
            () -> assertEquals(tasks, this.count(TASKS))
        );
    }

    @Test
    void writesEveryAccountForTheFirstSignInOfItsPersonToBind() {
        this.written(true);
        assertEquals(DemoCast.PEOPLE.size(), this.count(UNBOUND));
    }

    @Test
    void givesEachPersonTheirPortraitAndEachTaskItsPicture() {
        this.written(true);
        long tasks = DemoCast.PEOPLE.stream().mapToLong(person -> person.tasks().size()).sum();
        assertAll(
            () -> assertEquals(DemoCast.PEOPLE.size(), this.count(PORTRAITS)),
            () -> assertEquals(tasks, this.count(ATTACHMENTS))
        );
    }

    @Test
    void countsEachDueDayFromTheDayOfWriting() {
        this.written(true);
        LocalDate due = this.database.queryForObject(
            """
                SELECT task.due_on FROM task JOIN app_user ON app_user.id = task.owner_id
                WHERE app_user.email = ? AND task.title = ?""",
            LocalDate.class, "maja.kowalska@example.test", "Approve the holiday rota"
        );
        assertEquals(this.layer.today().minusDays(2), due);
    }

    @Test
    void letsEachPersonSignInThroughTheProviderAndKeepTheirTasks(@LocalServerPort int port) {
        this.written(true);
        HttpResponse<String> answer = new Caller(port).signIn("emily.carter@example.test", Caller.SECRET);
        assertAll(
            () -> assertTrue(answer.headers().firstValue(HttpHeaders.LOCATION).orElse("").endsWith("/")),
            () -> assertEquals(DemoCast.PEOPLE.size() - 1, this.count(UNBOUND)),
            () -> assertEquals(DemoCast.PEOPLE.size(), this.count(PEOPLE))
        );
    }

    @Test
    void writesNothingWhereAnyOfItsPeopleAlreadyExists() {
        DemoPerson second = DemoCast.PEOPLE.get(1);
        this.signIns.awaiting(new UserProfile(second.email(), second.fullName()), second.role());
        this.written(true);
        assertEquals(1L, this.count(PEOPLE));
    }

    @Test
    void writesNothingUnlessItIsAskedFor() {
        this.written(false);
        assertEquals(0L, this.count(PEOPLE));
    }
}

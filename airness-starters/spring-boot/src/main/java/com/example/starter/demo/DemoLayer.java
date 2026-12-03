package com.example.starter.demo;

import com.example.starter.identity.SignIns;
import com.example.starter.identity.UserProfile;
import com.example.starter.task.TaskContent;
import com.example.starter.task.Tasks;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * The application layer as the demonstration data reaches it: the few things writing a team needs, each
 * done through the service that owns it, so the rules and the audit trail apply as they do to a page.
 */
@Component
public final class DemoLayer {

    private final SignIns signIns;

    private final Tasks tasks;

    private final DemoSeeds seeds;

    /**
     * Reaches the application through the given services.
     *
     * @param signIns the accounts as the identity provider describes them
     * @param tasks   the tasks the users keep
     * @param seeds   the pictures of the demonstration, and the day it is written on
     */
    public DemoLayer(SignIns signIns, Tasks tasks, DemoSeeds seeds) {
        this.signIns = signIns;
        this.tasks = tasks;
        this.seeds = seeds;
    }

    /**
     * Answers whether an account has the given address.
     *
     * @param email the address
     * @return whether it is taken
     */
    boolean known(String email) {
        return this.signIns.known(email);
    }

    /**
     * Writes the account of the given person, which their first sign-in through the identity provider binds.
     *
     * @param person the person
     */
    void admit(DemoPerson person) {
        this.signIns.awaiting(new UserProfile(person.email(), person.fullName()), person.role());
    }

    /**
     * Writes a task for the signed-in reader.
     *
     * @param content the task
     * @return the reference of the task written
     */
    UUID create(TaskContent content) {
        return this.tasks.create(content);
    }

    /**
     * Gives the signed-in reader the portrait the demonstration ships for them.
     *
     * @param picture the path of the picture under the classpath
     */
    void portray(String picture) {
        this.seeds.portray(picture);
    }

    /**
     * Attaches the picture the demonstration ships for a task to that task, as its keeper.
     *
     * @param task    the reference of the task
     * @param picture the path of the picture under the classpath
     */
    void attach(UUID task, String picture) {
        this.seeds.attach(task, picture);
    }

    /**
     * Answers the day it is in the zone the application keeps.
     *
     * @return the day
     */
    LocalDate today() {
        return this.seeds.today();
    }
}

package com.gridscope;

import com.gridscope.model.JobRequest;
import com.gridscope.model.PriorityClass;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Spec;
import picocli.CommandLine.Model.CommandSpec;

@Command(
    name = "gridscope",
    subcommands = {
        Main.SubmitCommand.class,
        Main.StatusCommand.class,
        Main.CancelCommand.class
    },
    mixinStandardHelpOptions = true,
    version = "1.0.0"
)
public class Main implements Runnable {

    public static void main(String[] args) {
        int exitCode = new CommandLine(new Main()).execute(args);
        System.exit(exitCode);
    }

    @Override
    public void run() {
        CommandLine.usage(this, System.out);
    }

    @Command(name = "submit", description = "Submit a job to the cluster")
    static class SubmitCommand implements Runnable {
        @Spec CommandSpec spec;
        @CommandLine.Option(names = {"--name"}, required = true, description = "Unique job name") String name;
        @CommandLine.Option(names = {"--priority"}, defaultValue = "standard", description = "Priority class (critical, standard, batch)") String priority;
        @CommandLine.Option(names = {"--image"}, required = true, description = "Container image") String image;
        @CommandLine.Option(names = {"--cmd"}, required = true, description = "Command to run in container") String command;

        @Override
        public void run() {
            PriorityClass priorityClass = PriorityClass.fromString(priority);
            JobRequest request = new JobRequest(name, image, command, priorityClass);
            spec.commandLine().getOut().println("Submitted job: " + request.name() + " [priority=" + request.priority() + "]");
        }
    }

    @Command(name = "status", description = "Get status of a submitted job")
    static class StatusCommand implements Runnable {
        @Spec CommandSpec spec;
        @CommandLine.Option(names = {"--name"}, required = true, description = "Job name to query") String name;

        @Override
        public void run() {
            spec.commandLine().getOut().println("Status for job: " + name);
        }
    }

    @Command(name = "cancel", description = "Cancel a running job")
    static class CancelCommand implements Runnable {
        @Spec CommandSpec spec;
        @CommandLine.Option(names = {"--name"}, required = true, description = "Job name to cancel") String name;

        @Override
        public void run() {
            spec.commandLine().getOut().println("Cancelled job: " + name);
        }
    }
}

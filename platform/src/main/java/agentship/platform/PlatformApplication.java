package agentship.platform;

import agentship.worker.WorkerMain;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class PlatformApplication {
    public static void main(String[] args) {
        if (args.length > 0 && args[0].equals("--worker")) {
            WorkerMain.main(args);
            return;
        }
        SpringApplication.run(PlatformApplication.class, args);
    }
}

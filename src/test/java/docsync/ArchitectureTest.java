package docsync;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import io.modelcontextprotocol.client.McpSyncClient;
import java.io.FileOutputStream;
import java.io.FileWriter;
import java.io.PrintWriter;
import java.io.RandomAccessFile;
import java.net.http.HttpRequest;
import java.nio.file.Files;
import org.junit.jupiter.api.Test;

class ArchitectureTest {

    private static final String[] JDK_PACKAGES = {
            "java..", "javax..", "jdk..", "sun..", "com.sun..", "org.w3c..", "org.xml..",
            "org.ietf.jgss.."
    };

    private static final JavaClasses APPLICATION_CLASSES = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("docsync");

    private static final ArchRule DOMAIN_USES_JDK_ONLY = classes()
            .that().resideInAPackage("docsync.domain..")
            .should().onlyDependOnClassesThat()
            .resideInAnyPackage(append("docsync.domain..", JDK_PACKAGES));

    private static final ArchRule PORT_DEPENDS_ON_DOMAIN_AND_JDK_ONLY = classes()
            .that().resideInAPackage("docsync.port..")
            .should().onlyDependOnClassesThat()
            .resideInAnyPackage(append("docsync.port..", "docsync.domain..", JDK_PACKAGES));

    private static final ArchRule ADAPTERS_DO_NOT_DEPEND_ON_EACH_OTHER = slices()
            .matching("docsync.adapter.(**)")
            .should().notDependOnEachOther()
            .allowEmptyShould(true);

    @Test
    void domainUsesOnlyTheJdk() {
        DOMAIN_USES_JDK_ONLY.check(APPLICATION_CLASSES);
    }

    @Test
    void portsDependOnlyOnDomainAndTheJdk() {
        PORT_DEPENDS_ON_DOMAIN_AND_JDK_ONLY.check(APPLICATION_CLASSES);
    }

    @Test
    void adapterSlicesDoNotDependOnEachOther() {
        ADAPTERS_DO_NOT_DEPEND_ON_EACH_OTHER.check(APPLICATION_CLASSES);
    }

    @Test
    void onlyConsoleReporterUsesStandardOutputOrError() {
        noClasses().that().doNotHaveFullyQualifiedName("docsync.adapter.console.ConsoleReporter")
                .should().accessField(System.class, "out")
                .check(APPLICATION_CLASSES);
        noClasses().that().doNotHaveFullyQualifiedName("docsync.adapter.console.ConsoleReporter")
                .should().accessField(System.class, "err")
                .check(APPLICATION_CLASSES);
    }

    @Test
    void onlyRestAdapterUsesJdkHttpClient() {
        noClasses().that().resideOutsideOfPackage("docsync.adapter.jira.rest..")
                .should().dependOnClassesThat().resideInAPackage("java.net.http..")
                .check(APPLICATION_CLASSES);
    }

    @Test
    void onlyMcpAdapterStartsProcesses() {
        noClasses().that().resideOutsideOfPackage("docsync.adapter.jira.mcp..")
                .should().dependOnClassesThat().haveFullyQualifiedName(ProcessBuilder.class.getName())
                .check(APPLICATION_CLASSES);
        noClasses().that().resideOutsideOfPackage("docsync.adapter.jira.mcp..")
                .should().callMethod(Runtime.class, "exec")
                .check(APPLICATION_CLASSES);
    }

    @Test
    void applicationDoesNotDependOnGitLibrariesOrLaunchGitProcesses() {
        noClasses().should().dependOnClassesThat().resideInAnyPackage(
                "org.eclipse.jgit..", "com.github.git24j..",
                "org.apache.maven.scm.provider.git..")
                .check(APPLICATION_CLASSES);
        noClasses().should().callConstructor(ProcessBuilder.class)
                .check(APPLICATION_CLASSES);
        noClasses().should().callMethod(ProcessBuilder.class, "start")
                .check(APPLICATION_CLASSES);
        noClasses().should().callMethod(ProcessBuilder.class, "command")
                .check(APPLICATION_CLASSES);
        noClasses().should().callMethod(Runtime.class, "exec")
                .check(APPLICATION_CLASSES);
    }

    @Test
    void httpRequestsCannotUseNonGetMethods() {
        for (String method : new String[] {"POST", "PUT", "DELETE", "method"}) {
            noClasses().should().callMethod(HttpRequest.Builder.class, method)
                    .check(APPLICATION_CLASSES);
        }
    }

    @Test
    void onlyMcpJiraReaderCanCallMcpTools() {
        noClasses().that().doNotHaveFullyQualifiedName(
                        "docsync.adapter.jira.mcp.McpJiraReader")
                .should().callMethod(McpSyncClient.class, "callTool")
                .check(APPLICATION_CLASSES);
    }

    @Test
    void onlyAtomicFileWriterCallsFileWritingApis() {
        noClasses().that().doNotHaveFullyQualifiedName("docsync.adapter.fs.AtomicFileWriter")
                .should().callMethod(Files.class, "write")
                .check(APPLICATION_CLASSES);
        noClasses().that().doNotHaveFullyQualifiedName("docsync.adapter.fs.AtomicFileWriter")
                .should().callMethod(Files.class, "writeString")
                .check(APPLICATION_CLASSES);
        noClasses().that().doNotHaveFullyQualifiedName("docsync.adapter.fs.AtomicFileWriter")
                .should().callMethod(Files.class, "newOutputStream")
                .check(APPLICATION_CLASSES);
        noClasses().that().doNotHaveFullyQualifiedName("docsync.adapter.fs.AtomicFileWriter")
                .should().callMethod(Files.class, "newBufferedWriter")
                .check(APPLICATION_CLASSES);
        noClasses().that().doNotHaveFullyQualifiedName("docsync.adapter.fs.AtomicFileWriter")
                .should().callMethod(Files.class, "createFile")
                .check(APPLICATION_CLASSES);
        noClasses().that().doNotHaveFullyQualifiedName("docsync.adapter.fs.AtomicFileWriter")
                .should().callMethod(Files.class, "createDirectory")
                .check(APPLICATION_CLASSES);
        noClasses().that().doNotHaveFullyQualifiedName("docsync.adapter.fs.AtomicFileWriter")
                .should().callMethod(Files.class, "createTempFile")
                .check(APPLICATION_CLASSES);
        noClasses().that().doNotHaveFullyQualifiedName("docsync.adapter.fs.AtomicFileWriter")
                .should().callMethod(Files.class, "createDirectories")
                .check(APPLICATION_CLASSES);
        noClasses().that().doNotHaveFullyQualifiedName("docsync.adapter.fs.AtomicFileWriter")
                .should().callMethod(Files.class, "copy")
                .check(APPLICATION_CLASSES);
        noClasses().that().doNotHaveFullyQualifiedName("docsync.adapter.fs.AtomicFileWriter")
                .should().callMethod(Files.class, "move")
                .check(APPLICATION_CLASSES);
        noClasses().that().doNotHaveFullyQualifiedName("docsync.adapter.fs.AtomicFileWriter")
                .should().callMethod(Files.class, "delete")
                .check(APPLICATION_CLASSES);
        noClasses().that().doNotHaveFullyQualifiedName("docsync.adapter.fs.AtomicFileWriter")
                .should().callMethod(Files.class, "deleteIfExists")
                .check(APPLICATION_CLASSES);
        noClasses().that().doNotHaveFullyQualifiedName("docsync.adapter.fs.AtomicFileWriter")
                .should().callConstructor(FileOutputStream.class)
                .check(APPLICATION_CLASSES);
        noClasses().that().doNotHaveFullyQualifiedName("docsync.adapter.fs.AtomicFileWriter")
                .should().callConstructor(FileWriter.class)
                .check(APPLICATION_CLASSES);
        noClasses().that().doNotHaveFullyQualifiedName("docsync.adapter.fs.AtomicFileWriter")
                .should().callConstructor(PrintWriter.class)
                .check(APPLICATION_CLASSES);
        noClasses().that().doNotHaveFullyQualifiedName("docsync.adapter.fs.AtomicFileWriter")
                .should().callConstructor(RandomAccessFile.class)
                .check(APPLICATION_CLASSES);
    }

    @Test
    void onlyLayeredRedactorCreatesRedactedText() {
        noClasses().that().doNotHaveFullyQualifiedName("docsync.domain.redact.LayeredRedactor")
                .should().callMethod("docsync.domain.RedactedText", "fromRedactor")
                .check(APPLICATION_CLASSES);
    }

    private static String[] append(String first, String[] rest) {
        String[] result = new String[rest.length + 1];
        result[0] = first;
        System.arraycopy(rest, 0, result, 1, rest.length);
        return result;
    }

    private static String[] append(String first, String second, String[] rest) {
        String[] result = new String[rest.length + 2];
        result[0] = first;
        result[1] = second;
        System.arraycopy(rest, 0, result, 2, rest.length);
        return result;
    }
}

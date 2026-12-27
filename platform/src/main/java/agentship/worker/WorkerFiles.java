package agentship.worker;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;

/** Keep credentials and journals private without requesting POSIX attributes from NTFS. */
final class WorkerFiles {
    private WorkerFiles() {}

    static FileAttribute<?>[] permissions(Path path, boolean directory) {
        if (!path.getFileSystem().supportedFileAttributeViews().contains("posix")) {
            return new FileAttribute<?>[0];
        }
        return new FileAttribute<?>[]{PosixFilePermissions.asFileAttribute(
                PosixFilePermissions.fromString(directory ? "rwx------" : "rw-------"))};
    }

    static Path directory(Path path) throws IOException {
        Files.createDirectories(path, permissions(path, true));
        if (!Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Invalid worker directory");
        return path;
    }

    static Path temporary(Path directory, String prefix) throws IOException {
        Path file = Files.createTempFile(directory, prefix, ".tmp", permissions(directory, false));
        try {
            requirePrivate(file, false);
            return file;
        } catch (IOException error) {
            Files.deleteIfExists(file);
            throw error;
        }
    }

    static void requirePrivate(Path path, boolean directory) throws IOException {
        boolean valid = directory ? Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)
                : Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS);
        if (!valid) throw new IOException("Invalid worker state path");
        if (path.getFileSystem().supportedFileAttributeViews().contains("posix")) {
            if (!Files.getPosixFilePermissions(path, LinkOption.NOFOLLOW_LINKS).equals(
                    PosixFilePermissions.fromString(directory ? "rwx------" : "rw-------"))) {
                throw new IOException("Worker state permissions must be private");
            }
            return;
        }
        // A Windows user profile normally inherits only owner, SYSTEM and Administrators.
        // Reject broad ACLs rather than silently rewriting an existing user's permissions.
        var view = Files.getFileAttributeView(path, AclFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
        if (view == null) throw new IOException("Unsupported worker state filesystem");
        UserPrincipal owner = path.getFileSystem().getUserPrincipalLookupService()
                .lookupPrincipalByName(System.getProperty("user.name"));
        if (!view.getOwner().equals(owner)) throw new IOException("Worker state belongs to another user");
        boolean ownerGrant = false;
        for (var entry : view.getAcl()) {
            if (entry.type() != AclEntryType.ALLOW) continue;
            if (entry.principal().equals(owner) || entry.principal().getName().equalsIgnoreCase("\\OWNER RIGHTS")) {
                ownerGrant = true;
                continue;
            }
            String principal = entry.principal().getName();
            if (!principal.equalsIgnoreCase("NT AUTHORITY\\SYSTEM")
                    && !principal.equalsIgnoreCase("BUILTIN\\Administrators")) {
                throw new IOException("Worker state is shared");
            }
        }
        if (!ownerGrant) throw new IOException("Worker state ACL does not grant its owner access");
    }
}

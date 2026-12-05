package uncertaintree.utils;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Stream;

public class FileUtils {
    /**
	 * Recursively copies the contents of {@code source} into {@code target}. Directories are
	 * created; files are copied with {@link StandardCopyOption#REPLACE_EXISTING}. Skips any
	 * file (not directory) whose name is in {@code skipFileNames}; useful when some files
	 * are handled elsewhere (e.g. correspondence copied into a subfolder).
	 *
	 * @param source       the source directory
	 * @param target       the target directory
	 * @param skipFileNames file names to skip when encountered as files (optional)
	 */
	public static void copyDirectoryContents(Path source, Path target, String... skipFileNames) throws IOException {
		Set<String> skip = skipFileNames.length == 0 ? Set.of() : Set.copyOf(Arrays.asList(skipFileNames));
		try (Stream<Path> stream = Files.list(source)) {
			for (Path entry : stream.toList()) {
				String name = entry.getFileName().toString();
				if (!Files.isDirectory(entry) && skip.contains(name)) {
					continue;
				}
				Path dest = target.resolve(entry.getFileName());
				if (Files.isDirectory(entry)) {
					Files.createDirectories(dest);
					copyDirectoryContents(entry, dest, skipFileNames);
				} else {
					Files.copy(entry, dest, StandardCopyOption.REPLACE_EXISTING);
				}
			}
		}
	}

	/**
	 * Recursively deletes {@code dir} and all contents. If {@code dir} does not exist, does nothing.
	 */
	public static void deleteDirectoryRecursively(Path dir) throws IOException {
		if (Files.notExists(dir)) {
			return;
		}
		if (Files.isDirectory(dir)) {
			try (Stream<Path> stream = Files.list(dir)) {
				for (Path child : stream.toList()) {
					deleteDirectoryRecursively(child);
				}
			}
		}
		Files.delete(dir);
	}
}

package uncertaintree.vsum.execution;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;

import tools.vitruv.framework.views.CommittableView;
import tools.vitruv.framework.vsum.VirtualModel;
import uncertaintree.utils.FileUtils;
import uncertaintree.utils.VsumUtils;

public class CopyingVitruvViewProvider implements VsumViewProvider<VitruvTestViewDefinition> {

    private final VsumUtils util;
    private final VsumObjectResolver resolver;

    public CopyingVitruvViewProvider(VsumUtils util, VsumObjectResolver resolver) {
        if (util == null) {
            throw new IllegalArgumentException("util must not be null");
        }
        if (resolver == null) {
            throw new IllegalArgumentException("resolver must not be null");
        }
        this.util = util;
        this.resolver = resolver;
    }


    @Override
    public VsumViewSession checkoutIsolated(VitruvTestViewDefinition definition) {
        if (definition == null) {
            throw new IllegalArgumentException("definition must not be null");
        }
        try {
            Path tempDir = Files.createTempDirectory("uncertainty-vsum-");
            FileUtils.copyDirectoryContents(definition.nominalVsumDirectory(), tempDir);

            rewriteAbsolutePaths(definition.nominalVsumDirectory(), tempDir);

            VirtualModel vsum = util.createDefaultVirtualModel(
                    tempDir,
                    definition.changePropagationSpecifications()
            );

            CommittableView view = util.getDefaultView(
                        vsum,
                        definition.rootTypes()
                ).withChangeRecordingTrait();

            return new CopyingVitruvViewSession(
                    tempDir,
                    vsum,
                    view,
                    definition.rootTypes(),
                    resolver
            );
        } catch (IOException e) {
            throw new RuntimeException("Failed to create isolated VSUM checkout", e);
        }
    }

        /**
     * Rewrites absolute paths in vsum metadata files (models.models, uuid.uuid) so they
     * reference the new directory instead of the original source directory.
     */
    private void rewriteAbsolutePaths(Path originalDir, Path newDir) throws IOException {
        String originalUri = originalDir.toAbsolutePath().toUri().toString();
        String newUri = newDir.toAbsolutePath().toUri().toString();
        // Normalize to Vitruvius file URI format (file:/path instead of file:///path)
        String originalPrefix = normalizeFileUri(originalUri);
        String newPrefix = normalizeFileUri(newUri);

        Path vsumDir = newDir.resolve("vsum");
        rewriteFileContents(vsumDir.resolve("models.models"), originalPrefix, newPrefix);
        rewriteFileContents(vsumDir.resolve("uuid.uuid"), originalPrefix, newPrefix);
    }

    private String normalizeFileUri(String uri) {
        if (uri.startsWith("file:///")) {
            return "file:/" + uri.substring(8);
        }
        if (uri.startsWith("file://")) {
            return "file:" + uri.substring(6);
        }
        return uri;
    }

    private void rewriteFileContents(Path file, String oldStr, String newStr) throws IOException {
        if (!Files.isRegularFile(file)) {
            return;
        }
        String content = Files.readString(file, StandardCharsets.UTF_8);
        String updated = content.replace(oldStr, newStr);
        Files.writeString(file, updated, StandardCharsets.UTF_8);
    }
}
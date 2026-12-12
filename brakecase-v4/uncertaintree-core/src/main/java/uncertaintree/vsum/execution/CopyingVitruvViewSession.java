package uncertaintree.vsum.execution;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.eclipse.emf.common.util.TreeIterator;
import org.eclipse.emf.ecore.EObject;

import tools.vitruv.framework.views.CommittableView;
import tools.vitruv.framework.vsum.VirtualModel;
import uncertaintree.utils.FileUtils;
import uncertaintree.utils.VsumUtils;

public class CopyingVitruvViewSession implements VsumViewSession {

    private final Path tempDir;
    private final VirtualModel vsum;
    private CommittableView view;
    private final List<Class<?>> rootTypes;
    private final VsumObjectResolver resolver;
    private final VsumUtils vsumUtils = new VsumUtils();

    public CopyingVitruvViewSession(
            Path tempDir,
            VirtualModel vsum,
            CommittableView view,
            List<Class<?>> rootTypes,
            VsumObjectResolver resolver) {
        this.tempDir = tempDir;
        this.vsum = vsum;
        this.view = view;
        this.rootTypes = rootTypes;
        this.resolver = resolver;
    }

    @Override
    public EObject resolve(String objectHandle) {
        List<EObject> allObjects = new ArrayList<>();

        for (Class<?> rootType : rootTypes) {
            @SuppressWarnings("unchecked")
            Class<EObject> typedRoot = (Class<EObject>) rootType;

            for (EObject root : view.getRootObjects(typedRoot)) {
                allObjects.add(root);

                TreeIterator<EObject> iterator = root.eAllContents();
                while (iterator.hasNext()) {
                    allObjects.add(iterator.next());
                }
            }
        }

        EObject resolved = resolver.resolve(allObjects, objectHandle);
        if (resolved == null) {
            throw new IllegalStateException("Could not resolve EObject for handle: " + objectHandle);
        }
        return resolved;
    }

    @Override
    public EObject resolveInVsum(String objectHandle) {
        if (!(vsum instanceof tools.vitruv.framework.vsum.internal.InternalVirtualModel internal)) {
            return null;
        }
        List<EObject> allObjects = new ArrayList<>();
        for (org.eclipse.emf.ecore.resource.Resource r : internal.getViewSourceModels()) {
            TreeIterator<EObject> iterator = r.getAllContents();
            while (iterator.hasNext()) {
                allObjects.add(iterator.next());
            }
        }
        return resolver.resolve(allObjects, objectHandle);
    }

    @Override
    public void commit() {
        try {
            view.commitChanges();
        } catch (IllegalArgumentException e) {
            // No changes to commit (state matches nominal value); safe to ignore.
            if (!e.getMessage().contains("no concrete change")) {
                throw e;
            }
        }
        // After commit, consistency reactions have propagated changes in the VSUM.
        // Refresh the view so resolve() sees the propagated state.
        view = vsumUtils.getDefaultView(vsum, rootTypes).withChangeRecordingTrait();
    }

    @Override
    public Path getConcreteViewDirectory() {
        return tempDir;
    }

    @Override
    public List<Path> getConcreteModelFiles() {
        try {
            return Files.walk(tempDir)
                    .filter(Files::isRegularFile)
                    .filter(this::isConcreteModelFile)
                    .toList();
        } catch (IOException e) {
            throw new RuntimeException("Failed to collect concrete model files", e);
        }
    }

    private boolean isConcreteModelFile(Path path) {
        String fileName = path.getFileName().toString();

        if (fileName.equals("models.models")) {
            return false;
        }
        if (fileName.endsWith(".uuid")) {
            return false;
        }

        return true;
    }

    @Override
    public void close() {
        try {
            FileUtils.deleteDirectoryRecursively(tempDir);
        } catch (IOException e) {
            throw new RuntimeException("Failed to clean up temp VSUM checkout", e);
        }
    }
}
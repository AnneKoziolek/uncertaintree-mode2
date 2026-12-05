package uncertaintree.vsum.execution;

import java.nio.file.Path;
import java.util.List;

import org.eclipse.emf.ecore.EObject;

public interface VsumViewSession extends AutoCloseable {

    /**
     * Resolves an EObject in the checked-out view by stable handle.
     */
    EObject resolve(String objectHandle);

    /**
     * Commits the current working copy so consistency preservation is triggered.
     */
    void commit();

    /**
     * Path of the isolated concrete checkout for OCL evaluation.
     */
    Path getConcreteViewDirectory();

    List<Path> getConcreteModelFiles();

    /**
     * Discards the isolated working copy/resources.
     */
    @Override
    void close();
}
package uncertaintree.ocl;

import java.nio.file.Path;
import java.util.List;

public class MultiModelOclConfiguration {

    private final Path oclFile;
    private final List<Path> ecoreFiles;

    public MultiModelOclConfiguration(Path oclFile, List<Path> ecoreFiles) {
        this.oclFile = oclFile;
        this.ecoreFiles = ecoreFiles;
    }

    public Path getOclFile() {
        return oclFile;
    }

    public List<Path> getEcoreFiles() {
        return ecoreFiles;
    }
}
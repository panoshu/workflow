package com.alpha.file.domain.port;

import com.alpha.file.domain.model.FileId;
import com.alpha.file.domain.model.FileObject;

import java.util.Optional;

public interface FileObjectRepository {

  void save(FileObject fileObject);

  Optional<FileObject> findById(FileId fileId);
}

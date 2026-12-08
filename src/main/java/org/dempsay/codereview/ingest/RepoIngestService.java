package org.dempsay.codereview.ingest;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.dempsay.codereview.support.ExceptionalSupport;
import org.dempsay.utils.exceptional.api.ExceptionalListener;
import org.dempsay.utils.exceptional.api.ExceptionalResponse;

/**
 * Ingests reviewable files from a git repository.
 * 
 * @since 1.0.0
 * @author Shawn Dempsay {@literal <shawn@dempsay.org>}
 */
public final class RepoIngestService {

  private RepoIngestService() {
  }

  /**
   * Ingests files according to the request.
   * 
   * @param request the request
   * @return the result
   * @since 1.0.0
 */
  public static ExceptionalResponse<List<ChangedFile>> ingest(final RepoIngestRequest request) {
    return ingest(request, null);
  }

  /**
   * Ingests files according to the request.
   * 
   * @param request the request
   * @param listener the listener
   * @return the result
   * @since 1.0.0
 */
  public static ExceptionalResponse<List<ChangedFile>> ingest(
      final RepoIngestRequest request,
      final ExceptionalListener listener
  ) {
    if (!GitRunner.isGitRepository(request.repoRoot())) {
      return ExceptionalSupport.fail(
          listener,
          new IllegalArgumentException("Not a git repository: " + request.repoRoot().toAbsolutePath())
      );
    }

    return listReviewablePaths(request, listener)
        .chain((pathsListener, paths) -> readAllRepoFiles(request, paths, 0, new ArrayList<>(), pathsListener), listener);
  }

  private static ExceptionalResponse<List<String>> listReviewablePaths(
      final RepoIngestRequest request,
      final ExceptionalListener listener
  ) {
    return GitRunner.runLines(request.repoRoot(), listener, "ls-files")
        .chain((trackedListener, tracked) -> GitRunner.runLines(
            request.repoRoot(),
            trackedListener,
            "ls-files",
            "--others",
            "--exclude-standard"
        ).chain((untrackedListener, untracked) -> {
          final Set<String> paths = new LinkedHashSet<>();
          paths.addAll(tracked);
          paths.addAll(untracked);

          final List<String> reviewable = new ArrayList<>();
          for (final String path : paths) {
            if (RepoPathFilter.exclusionReason(path, request).isEmpty()) {
              reviewable.add(path);
            }
          }
          return ExceptionalResponse.success(List.copyOf(reviewable));
        }, trackedListener), listener);
  }

  private static ExceptionalResponse<List<ChangedFile>> readAllRepoFiles(
      final RepoIngestRequest request,
      final List<String> paths,
      final int index,
      final List<ChangedFile> files,
      final ExceptionalListener listener
  ) {
    if (index >= paths.size()) {
      return ExceptionalResponse.success(List.copyOf(files));
    }

    return readRepoFile(request.repoRoot(), paths.get(index), request.maxFileKb() * 1024, listener)
        .chain((fileListener, changedFile) ->
            readAllRepoFiles(request, paths, index + 1, append(files, changedFile), listener),
            listener
        );
  }

  private static List<ChangedFile> append(final List<ChangedFile> files, final ChangedFile changedFile) {
    final List<ChangedFile> next = new ArrayList<>(files);
    next.add(changedFile);
    return next;
  }

  private static ExceptionalResponse<ChangedFile> readRepoFile(
      final Path repoRoot,
      final String relativePath,
      final int maxFileBytes,
      final ExceptionalListener listener
  ) {
    final Path filePath = repoRoot.resolve(relativePath);
    if (!Files.isRegularFile(filePath)) {
      return ExceptionalResponse.success(
          ChangedFile.skipped(relativePath, ChangeType.EXISTING, "Not a regular file")
      );
    }

    // Read raw bytes: Files.readString throws MalformedInputException on non-UTF-8
    // (binary) files, which used to abort the whole repo ingest with only the
    // decoder's message ("Input length = N").
    return ExceptionalSupport.supply(() -> Files.readAllBytes(filePath), readFailureListener(relativePath, listener))
        .chain((readListener, bytes) -> decodeRepoFile(relativePath, bytes, maxFileBytes), listener);
  }

  private static ExceptionalResponse<ChangedFile> decodeRepoFile(
      final String relativePath,
      final byte[] bytes,
      final int maxFileBytes
  ) {
    if (containsNul(bytes)) {
      return ExceptionalResponse.success(
          ChangedFile.skipped(relativePath, ChangeType.EXISTING, "Binary file")
      );
    }

    // Decode strictly, with no listener: a decoding failure here means "binary",
    // not an error, so it must not be recorded as the command's failure message.
    final ExceptionalResponse<String> decoded = ExceptionalSupport.supply(() -> decodeUtf8Strict(bytes));
    if (decoded.wasError()) {
      return ExceptionalResponse.success(
          ChangedFile.skipped(relativePath, ChangeType.EXISTING, "Binary file (not valid UTF-8)")
      );
    }

    final String content = decoded.response();
    if (content.length() > maxFileBytes) {
      return ExceptionalResponse.success(
          ChangedFile.skipped(
              relativePath,
              ChangeType.EXISTING,
              "File exceeds maxDiffKb limit (" + (maxFileBytes / 1024) + " KB)"
          )
      );
    }
    return ExceptionalResponse.success(ChangedFile.included(relativePath, ChangeType.EXISTING, content));
  }

  private static String decodeUtf8Strict(final byte[] bytes) throws CharacterCodingException {
    return StandardCharsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
        .decode(ByteBuffer.wrap(bytes))
        .toString();
  }

  private static boolean containsNul(final byte[] bytes) {
    for (final byte value : bytes) {
      if (value == 0) {
        return true;
      }
    }
    return false;
  }

  /**
   * Wraps read failures so the reported message names the file that could not be read.
   *
   * @param relativePath the repository-relative path being read
   * @param listener the downstream listener, may be null
   * @return a listener that reports a file-specific message, or null when listener is null
   * @since 1.0.0
   */
  private static ExceptionalListener readFailureListener(
      final String relativePath,
      final ExceptionalListener listener
  ) {
    if (listener == null) {
      return null;
    }
    return error -> listener.onError(new IOException("Failed to read repository file '" + relativePath + "'", error));
  }
}

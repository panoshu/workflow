package com.alpha.file.infrastructure.parser;

import com.alpha.core.exception.BusinessException;
import com.alpha.core.exception.SystemException;
import com.alpha.file.application.port.FormParseHandler;
import com.alpha.file.application.port.FormProfileAdminPort;
import com.alpha.file.domain.exception.FileError;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * FormProfileAdminPort 的基础设施层适配器：连接 JdbcFormParseProfileRepository 与 FesodStreamingFormParser。
 */
@Component
public class FormProfileAdminAdapter implements FormProfileAdminPort {

  private final JdbcFormParseProfileRepository repository;
  private final FesodStreamingFormParser formParser;

  public FormProfileAdminAdapter(
      JdbcFormParseProfileRepository repository,
      FesodStreamingFormParser formParser) {
    this.repository = repository;
    this.formParser = formParser;
  }

  @Override
  public List<ProfileSpec> findAll() {
    return repository.findAll().stream().map(FormProfileAdminAdapter::toSpec).toList();
  }

  @Override
  public Optional<ProfileSpec> findByKey(String profileKey) {
    return repository.findByKey(profileKey).map(FormProfileAdminAdapter::toSpec);
  }

  @Override
  public ProfileSpec save(ProfileSpec profile) {
    return toSpec(repository.save(toInfra(profile)));
  }

  @Override
  public void deleteByKey(String profileKey) {
    repository.deleteByKey(profileKey);
  }

  @Override
  public ProfileTestResult testWithUploadedForm(
      String profileKey, String bizType, String customerCode, String filename, InputStream excelStream) {
    FormParseProfile profile;
    if (profileKey != null && !profileKey.isBlank()) {
      profile = repository.findByKey(profileKey)
          .orElseThrow(() -> new BusinessException(FileError.PARSE_PROFILE_NOT_FOUND).withUserDetail(profileKey));
    } else {
      Map<String, String> ctx = new HashMap<>();
      if (customerCode != null && !customerCode.isBlank()) {
        ctx.put("customerCode", customerCode);
      }
      profile = repository.resolve(bizType, ctx)
          .orElseThrow(() -> new BusinessException(FileError.PARSE_PROFILE_NOT_FOUND).withUserDetail(bizType));
    }

    Path tempDir = null;
    try {
      tempDir = Files.createTempDirectory("profile-test-");
      FormParseHandler.ParseOutput output = formParser.parseWithProfile(profile, excelStream, tempDir);
      List<SplitSummary> splits = output.splits().stream()
          .map(s -> new SplitSummary(s.splitKey(), s.rowCount(), s.errorCount()))
          .toList();
      return new ProfileTestResult(
          profile.profileKey(), filename, output.totalRows(), output.errorCount(),
          output.errorCount() == 0, splits);
    } catch (BusinessException ex) {
      throw ex;
    } catch (Exception ex) {
      throw new SystemException(FileError.FORM_PARSE_FAILED, ex);
    } finally {
      if (tempDir != null) {
        try (var walk = Files.walk(tempDir)) {
          walk.sorted(Comparator.reverseOrder()).forEach(p -> {
            try { Files.deleteIfExists(p); } catch (Exception ignored) {}
          });
        } catch (Exception ignored) {}
      }
    }
  }

  private static ProfileSpec toSpec(FormParseProfile p) {
    return new ProfileSpec(
        p.profileKey(),
        p.bizType(),
        p.description(),
        p.splitBy(),
        p.headerAnchors() == null ? List.of() : p.headerAnchors().stream()
            .map(a -> new ProfileSpec.KvAnchor(a.label(), a.targetField(), a.required())).toList(),
        p.footerAnchors() == null ? List.of() : p.footerAnchors().stream()
            .map(a -> new ProfileSpec.KvAnchor(a.label(), a.targetField(), a.required())).toList(),
        p.tableSection() == null ? null : new ProfileSpec.TableSection(
            p.tableSection().codeRowAnchor(), p.tableSection().headerRowOffset(),
            p.tableSection().dataStartOffset(), p.tableSection().endMarkerCol0()),
        p.columns() == null ? List.of() : p.columns().stream()
            .map(c -> new ProfileSpec.ColumnRule(
                c.code(), c.targetField(), c.required(), c.type(), c.maxLength(), c.min(), c.max(), c.regex()))
            .toList(),
        p.crossFieldRules() == null ? List.of() : p.crossFieldRules().stream()
            .map(r -> new ProfileSpec.CrossFieldRule(r.name(), r.expression(), r.field(), r.message()))
            .toList());
  }

  private static FormParseProfile toInfra(ProfileSpec p) {
    return new FormParseProfile(
        p.profileKey(),
        p.bizType(),
        p.description(),
        p.splitBy(),
        p.headerAnchors() == null ? List.of() : p.headerAnchors().stream()
            .map(a -> new FormParseProfile.KvAnchor(a.label(), a.targetField(), a.required())).toList(),
        p.footerAnchors() == null ? List.of() : p.footerAnchors().stream()
            .map(a -> new FormParseProfile.KvAnchor(a.label(), a.targetField(), a.required())).toList(),
        p.tableSection() == null ? null : new FormParseProfile.TableSection(
            p.tableSection().codeRowAnchor(), p.tableSection().headerRowOffset(),
            p.tableSection().dataStartOffset(), p.tableSection().endMarkerCol0()),
        p.columns() == null ? List.of() : p.columns().stream()
            .map(c -> new FormParseProfile.ColumnRule(
                c.code(), c.targetField(), c.required(), c.type(), c.maxLength(), c.min(), c.max(), c.regex()))
            .toList(),
        p.crossFieldRules() == null ? List.of() : p.crossFieldRules().stream()
            .map(r -> new FormParseProfile.CrossFieldRule(r.name(), r.expression(), r.field(), r.message()))
            .toList());
  }
}

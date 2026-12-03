/**
 * SPDX-FileCopyrightText: (c) 2026 Liferay, Inc. https://liferay.com
 * SPDX-License-Identifier: LGPL-2.1-or-later OR LicenseRef-Liferay-DXP-EULA-2.0.0-2023-06
 */

package com.liferay.portal.upgrade.recorder;

import com.liferay.petra.string.StringBundler;
import com.liferay.petra.string.StringPool;
import com.liferay.portal.kernel.dao.db.DBManagerUtil;
import com.liferay.portal.kernel.dao.db.DBType;
import com.liferay.portal.kernel.json.JSONObject;
import com.liferay.portal.kernel.json.JSONUtil;
import com.liferay.portal.kernel.log.Log;
import com.liferay.portal.kernel.log.LogFactoryUtil;
import com.liferay.portal.kernel.upgrade.UpgradeStep;
import com.liferay.portal.kernel.upgrade.recorder.UpgradeSQLRecorder;
import com.liferay.portal.kernel.upgrade.util.UpgradeProcessUtil;
import com.liferay.portal.kernel.util.FileUtil;
import com.liferay.portal.kernel.util.ReleaseInfo;
import com.liferay.portal.kernel.util.Validator;

import java.io.File;
import java.io.IOException;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;

import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * @author István András Dézsi
 */
public class UpgradeAuditRecorder {

	public static String getClassName(UpgradeStep upgradeStep) {
		Class<?> clazz = upgradeStep.getClass();

		if (!clazz.isAnonymousClass()) {
			return clazz.getName();
		}

		Method enclosingMethod = clazz.getEnclosingMethod();

		if ((enclosingMethod == null) ||
			!Modifier.isStatic(enclosingMethod.getModifiers())) {

			return clazz.getName();
		}

		Class<?> enclosingClass = clazz.getEnclosingClass();

		return StringBundler.concat(
			enclosingClass.getName(), StringPool.POUND,
			enclosingMethod.getName());
	}

	public static synchronized void recordFailure(
		String bundleSymbolicName, String fromSchemaVersionString,
		String origin, int position, StackTraceElement sourceStackTraceElement,
		Throwable throwable, String toSchemaVersionString,
		UpgradeStep upgradeStep) {

		if (_fileSupplier == null) {
			return;
		}

		String sql = null;

		UpgradeSQLRecorder.FailedSQL failedSQL =
			UpgradeSQLRecorder.getFailedSQL(throwable);

		if (failedSQL != null) {
			sql = failedSQL.getSQL();
		}

		Throwable rootCauseThrowable = throwable;

		while (rootCauseThrowable.getCause() != null) {
			rootCauseThrowable = rootCauseThrowable.getCause();
		}

		String cause = rootCauseThrowable.getMessage();

		if (Validator.isNull(cause)) {
			cause = rootCauseThrowable.toString();
		}

		JSONObject jsonObject = JSONUtil.put(
			"cause", cause
		).put(
			"className", getClassName(upgradeStep)
		).put(
			"companyId", _NULL
		).put(
			"object", _getJSONValue(_getObjectJSONObject(sql))
		).put(
			"sourceClassName", _NULL
		).put(
			"sourceLineNumber", _NULL
		).put(
			"sql", _getJSONValue(sql)
		).put(
			"step",
			JSONUtil.put(
				"buildNumber", _NULL
			).put(
				"bundleSymbolicName", bundleSymbolicName
			).put(
				"fromSchemaVersion", _getJSONValue(fromSchemaVersionString)
			).put(
				"origin", _getJSONValue(origin)
			).put(
				"position", position
			).put(
				"toSchemaVersion", _getJSONValue(toSchemaVersionString)
			)
		).put(
			"type", "failure"
		);

		if (sourceStackTraceElement != null) {
			jsonObject.put(
				"sourceClassName", sourceStackTraceElement.getClassName());

			if (sourceStackTraceElement.getLineNumber() >= 0) {
				jsonObject.put(
					"sourceLineNumber",
					sourceStackTraceElement.getLineNumber());
			}
		}

		try {
			if (_file == null) {
				_file = _fileSupplier.get();

				DBType dbType = DBManagerUtil.getDBType();

				String kind = "portal";

				if (UpgradeProcessUtil.isUpgradeClient()) {
					kind = "upgradeClient";
				}

				Instant instant = Instant.now();

				_write(
					JSONUtil.put(
						"database", JSONUtil.put("dbType", dbType.getName())
					).put(
						"formatVersion", 1
					).put(
						"runtime",
						JSONUtil.put(
							"buildNumber", ReleaseInfo.getBuildNumber()
						).put(
							"kind", kind
						)
					).put(
						"timestamp",
						DateTimeFormatter.ISO_INSTANT.format(
							instant.truncatedTo(ChronoUnit.SECONDS))
					).put(
						"type", "header"
					));
			}

			_write(jsonObject);
		}
		catch (IOException ioException) {
			if (_log.isWarnEnabled()) {
				_log.warn("Unable to write upgrade audit record", ioException);
			}
		}
	}

	public static synchronized void start(Supplier<File> fileSupplier) {
		_fileSupplier = fileSupplier;
	}

	public static synchronized void stop() {
		_file = null;
		_fileSupplier = null;
	}

	private static Object _getJSONValue(Object value) {
		if (value == null) {
			return _NULL;
		}

		return value;
	}

	private static JSONObject _getObjectJSONObject(String sql) {
		if (sql == null) {
			return null;
		}

		Matcher matcher = _indexPattern.matcher(sql);

		if (matcher.find()) {
			return JSONUtil.put(
				"columnName", _NULL
			).put(
				"indexName", matcher.group(1)
			).put(
				"tableName", matcher.group(2)
			).put(
				"type", "index"
			);
		}

		matcher = _tablePattern.matcher(sql);

		if (matcher.find()) {
			return JSONUtil.put(
				"columnName", _NULL
			).put(
				"indexName", _NULL
			).put(
				"tableName", matcher.group(1)
			).put(
				"type", "table"
			);
		}

		return null;
	}

	private static void _write(JSONObject jsonObject) throws IOException {
		FileUtil.write(
			_file, jsonObject.toString() + StringPool.NEW_LINE, false, true);
	}

	private static final Object _NULL = org.json.JSONObject.NULL;

	private static final Log _log = LogFactoryUtil.getLog(
		UpgradeAuditRecorder.class);

	private static File _file;
	private static Supplier<File> _fileSupplier;
	private static final Pattern _indexPattern = Pattern.compile(
		"^create\\s+(?:unique\\s+)?index\\s+(\\w+)\\s+on\\s+(\\w+)",
		Pattern.CASE_INSENSITIVE);
	private static final Pattern _tablePattern = Pattern.compile(
		"^(?:alter\\s+table|delete\\s+from|drop\\s+table(?:\\s+if\\s+" +
			"exists)?|insert\\s+into|update)\\s+(\\w+)",
		Pattern.CASE_INSENSITIVE);

}
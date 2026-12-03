/**
 * SPDX-FileCopyrightText: (c) 2026 Liferay, Inc. https://liferay.com
 * SPDX-License-Identifier: LGPL-2.1-or-later OR LicenseRef-Liferay-DXP-EULA-2.0.0-2023-06
 */

package com.liferay.portal.upgrade.recorder;

import com.liferay.petra.lang.SafeCloseable;
import com.liferay.petra.string.StringPool;
import com.liferay.portal.json.JSONFactoryImpl;
import com.liferay.portal.kernel.dao.db.DBManagerUtil;
import com.liferay.portal.kernel.dao.db.DBType;
import com.liferay.portal.kernel.json.JSONFactoryUtil;
import com.liferay.portal.kernel.json.JSONObject;
import com.liferay.portal.kernel.security.auth.CompanyThreadLocal;
import com.liferay.portal.kernel.test.util.PropsValuesTestUtil;
import com.liferay.portal.kernel.test.util.RandomTestUtil;
import com.liferay.portal.kernel.upgrade.DummyUpgradeStep;
import com.liferay.portal.kernel.upgrade.UpgradeException;
import com.liferay.portal.kernel.upgrade.recorder.UpgradeSQLRecorder;
import com.liferay.portal.kernel.util.FileUtil;
import com.liferay.portal.kernel.util.SetUtil;
import com.liferay.portal.kernel.util.StringUtil;
import com.liferay.portal.test.log.LogCapture;
import com.liferay.portal.test.log.LoggerTestUtil;
import com.liferay.portal.test.rule.LiferayUnitTestRule;
import com.liferay.portal.util.FileImpl;

import java.io.File;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;

import java.util.List;

import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;

import org.mockito.MockedStatic;
import org.mockito.Mockito;

/**
 * @author István András Dézsi
 */
public class UpgradeAuditRecorderTest {

	@ClassRule
	@Rule
	public static final LiferayUnitTestRule liferayUnitTestRule =
		LiferayUnitTestRule.INSTANCE;

	@BeforeClass
	public static void setUpClass() {
		FileUtil fileUtil = new FileUtil();

		fileUtil.setFile(new FileImpl());

		JSONFactoryUtil jsonFactoryUtil = new JSONFactoryUtil();

		jsonFactoryUtil.setJSONFactory(new JSONFactoryImpl());
	}

	@Test
	public void testRecordFailure() throws Exception {
		File file = File.createTempFile("upgrade_audit", ".jsonl");

		try (MockedStatic<DBManagerUtil> dbManagerUtilMockedStatic =
				Mockito.mockStatic(DBManagerUtil.class)) {

			dbManagerUtilMockedStatic.when(
				DBManagerUtil::getDBType
			).thenReturn(
				DBType.POSTGRESQL
			);

			UpgradeAuditRecorder.start(file);

			UpgradeSQLRecorder.start();

			_testRecordFailure(
				null, "IX_TestTable", "TestTable", "index", file, false,
				"create index IX_TestTable on TestTable (testColumn)");
			_testRecordFailure(
				null, "IX_TestTable", "TestTable", "index", file, false,
				"create unique index IX_TestTable on TestTable (testColumn)");
			_testRecordFailure(
				null, "IX_TestTable", "TestTable", "index", file, false,
				"drop index IX_TestTable on TestTable");
			_testRecordFailure(
				null, "IX_TestTable", null, "index", file, false,
				"drop index IX_TestTable");
			_testRecordFailure(
				null, null, "TestTable", "table", file, false,
				"alter table TestTable add testColumn LONG");
			_testRecordFailure(
				null, null, "TestTable", "table", file, false,
				"create table TestTable (testColumn LONG)");
			_testRecordFailure(
				null, null, "TestTable", "table", file, false,
				"create table if not exists TestTable (testColumn LONG)");
			_testRecordFailure(
				null, null, "TestTable", "table", file, false,
				"delete from TestTable where testColumn = 1");
			_testRecordFailure(
				null, null, "TestTable", "table", file, false,
				"drop table TestTable");
			_testRecordFailure(
				null, null, "TestTable", "table", file, false,
				"drop table if exists TestTable");
			_testRecordFailure(
				null, null, "TestTable", "table", file, false,
				"insert into TestTable (testColumn) values (1)");
			_testRecordFailure(
				null, null, "TestTable", "table", file, false,
				"update TestTable set testColumn = 1");
			_testRecordFailure(
				null, null, "TestTable", "table", file, true,
				"update TestTable set testColumn = ?");
			_testRecordFailure(
				null, null, null, null, file, false,
				"select testColumn from TestTable");

			long companyId = RandomTestUtil.randomLong();

			try (SafeCloseable safeCloseable1 =
					CompanyThreadLocal.setCompanyIdWithSafeCloseable(companyId);
				SafeCloseable safeCloseable2 =
					PropsValuesTestUtil.swapWithSafeCloseable(
						"DATABASE_PARTITION_ENABLED", true)) {

				_testRecordFailure(
					companyId, null, "TestTable", "table", file, false,
					"update TestTable set testColumn = 1");
			}

			IllegalStateException illegalStateException =
				new IllegalStateException();

			_recordFailure(illegalStateException);

			String content = FileUtil.read(file);

			String[] lines = StringUtil.splitLines(content);

			JSONObject jsonObject = JSONFactoryUtil.createJSONObject(lines[0]);

			JSONObject databaseJSONObject = jsonObject.getJSONObject(
				"database");

			Assert.assertEquals(
				"postgresql", databaseJSONObject.getString("dbType"));

			JSONObject runtimeJSONObject = jsonObject.getJSONObject("runtime");

			Assert.assertEquals("portal", runtimeJSONObject.getString("kind"));

			Assert.assertEquals("header", jsonObject.getString("type"));

			jsonObject = JSONFactoryUtil.createJSONObject(
				lines[lines.length - 1]);

			Assert.assertEquals(
				illegalStateException.toString(),
				jsonObject.getString("cause"));
			Assert.assertTrue(jsonObject.isNull("sql"));
			Assert.assertEquals(
				SetUtil.fromArray(
					"cause", "className", "companyId", "object",
					"sourceClassName", "sourceLineNumber", "sql", "step",
					"type"),
				jsonObject.keySet());

			try (LogCapture logCapture = LoggerTestUtil.configureLog4JLogger(
					UpgradeAuditRecorder.class.getName(),
					LoggerTestUtil.WARN)) {

				UpgradeAuditRecorder.recordFailure(
					RandomTestUtil.randomString(), null, null, 0, null,
					illegalStateException, null, null);

				List<String> messages = logCapture.getMessages();

				Assert.assertTrue(
					messages.contains("Unable to write upgrade audit record"));
			}

			UpgradeAuditRecorder.stop();

			_recordFailure(illegalStateException);

			Assert.assertEquals(content, FileUtil.read(file));
		}
		finally {
			UpgradeAuditRecorder.stop();

			UpgradeSQLRecorder.stop();

			file.delete();
		}
	}

	private void _recordFailure(Throwable throwable) {
		UpgradeAuditRecorder.recordFailure(
			RandomTestUtil.randomString(), null, null, 0, null,
			new UpgradeException(throwable), null, new DummyUpgradeStep());
	}

	private void _testRecordFailure(
			Long expectedCompanyId, String expectedIndexName,
			String expectedTableName, String expectedType, File file,
			boolean prepared, String sql)
		throws Exception {

		Connection connection = Mockito.mock(Connection.class);

		String message = RandomTestUtil.randomString();

		if (prepared) {
			PreparedStatement preparedStatement = Mockito.mock(
				PreparedStatement.class);

			Mockito.when(
				preparedStatement.executeUpdate()
			).thenThrow(
				new SQLException(message)
			);

			Mockito.when(
				connection.prepareStatement(sql)
			).thenReturn(
				preparedStatement
			);
		}
		else {
			Statement statement = Mockito.mock(Statement.class);

			Mockito.when(
				statement.executeUpdate(sql)
			).thenThrow(
				new SQLException(message)
			);

			Mockito.when(
				connection.createStatement()
			).thenReturn(
				statement
			);
		}

		Connection wrappedConnection = UpgradeSQLRecorder.getConnectionWrapper(
			connection);

		try {
			if (prepared) {
				PreparedStatement wrappedPreparedStatement =
					wrappedConnection.prepareStatement(sql);

				wrappedPreparedStatement.executeUpdate();
			}
			else {
				Statement wrappedStatement =
					wrappedConnection.createStatement();

				wrappedStatement.executeUpdate(sql);
			}

			Assert.fail();
		}
		catch (SQLException sqlException) {
			_recordFailure(sqlException);
		}

		String[] lines = StringUtil.splitLines(FileUtil.read(file));

		JSONObject jsonObject = JSONFactoryUtil.createJSONObject(
			lines[lines.length - 1]);

		Assert.assertEquals(message, jsonObject.getString("cause"));

		if (expectedCompanyId == null) {
			Assert.assertTrue(jsonObject.isNull("companyId"));
		}
		else {
			Assert.assertEquals(
				expectedCompanyId.longValue(), jsonObject.getLong("companyId"));
		}

		Assert.assertEquals(
			sql + StringPool.SEMICOLON, jsonObject.getString("sql"));

		if (expectedType == null) {
			Assert.assertTrue(jsonObject.isNull("object"));

			return;
		}

		JSONObject objectJSONObject = jsonObject.getJSONObject("object");

		if (expectedIndexName == null) {
			Assert.assertTrue(objectJSONObject.isNull("indexName"));
		}
		else {
			Assert.assertEquals(
				expectedIndexName, objectJSONObject.getString("indexName"));
		}

		if (expectedTableName == null) {
			Assert.assertTrue(objectJSONObject.isNull("tableName"));
		}
		else {
			Assert.assertEquals(
				expectedTableName, objectJSONObject.getString("tableName"));
		}

		Assert.assertEquals(expectedType, objectJSONObject.getString("type"));
		Assert.assertEquals(
			SetUtil.fromArray("columnName", "indexName", "tableName", "type"),
			objectJSONObject.keySet());
	}

}
/**
 * SPDX-FileCopyrightText: (c) 2026 Liferay, Inc. https://liferay.com
 * SPDX-License-Identifier: LGPL-2.1-or-later OR LicenseRef-Liferay-DXP-EULA-2.0.0-2023-06
 */

package com.liferay.portal.upgrade.recorder;

import com.liferay.petra.string.StringPool;
import com.liferay.portal.json.JSONFactoryImpl;
import com.liferay.portal.kernel.dao.db.DBManagerUtil;
import com.liferay.portal.kernel.dao.db.DBType;
import com.liferay.portal.kernel.json.JSONFactoryUtil;
import com.liferay.portal.kernel.json.JSONObject;
import com.liferay.portal.kernel.test.util.RandomTestUtil;
import com.liferay.portal.kernel.upgrade.DummyUpgradeStep;
import com.liferay.portal.kernel.upgrade.UpgradeException;
import com.liferay.portal.kernel.upgrade.recorder.UpgradeSQLRecorder;
import com.liferay.portal.kernel.util.FileUtil;
import com.liferay.portal.kernel.util.SetUtil;
import com.liferay.portal.kernel.util.StringUtil;
import com.liferay.portal.test.rule.LiferayUnitTestRule;
import com.liferay.portal.util.FileImpl;

import java.io.File;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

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

			UpgradeAuditRecorder.start(() -> file);

			UpgradeSQLRecorder.start();

			_testRecordFailure(
				"IX_TestTable", "TestTable", "index", file,
				"create index IX_TestTable on TestTable (testColumn)");
			_testRecordFailure(
				"IX_TestTable", "TestTable", "index", file,
				"create unique index IX_TestTable on TestTable (testColumn)");
			_testRecordFailure(
				null, "TestTable", "table", file,
				"alter table TestTable add testColumn LONG");
			_testRecordFailure(
				null, "TestTable", "table", file,
				"delete from TestTable where testColumn = 1");
			_testRecordFailure(
				null, "TestTable", "table", file, "drop table TestTable");
			_testRecordFailure(
				null, "TestTable", "table", file,
				"drop table if exists TestTable");
			_testRecordFailure(
				null, "TestTable", "table", file,
				"insert into TestTable (testColumn) values (1)");
			_testRecordFailure(
				null, "TestTable", "table", file,
				"update TestTable set testColumn = 1");
			_testRecordFailure(
				null, null, null, file, "select testColumn from TestTable");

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
			String expectedIndexName, String expectedTableName,
			String expectedType, File file, String sql)
		throws Exception {

		Connection connection = Mockito.mock(Connection.class);

		Statement statement = Mockito.mock(Statement.class);

		String message = RandomTestUtil.randomString();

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

		Connection wrappedConnection = UpgradeSQLRecorder.getConnectionWrapper(
			connection);

		Statement wrappedStatement = wrappedConnection.createStatement();

		try {
			wrappedStatement.executeUpdate(sql);

			Assert.fail();
		}
		catch (SQLException sqlException) {
			_recordFailure(sqlException);
		}

		String[] lines = StringUtil.splitLines(FileUtil.read(file));

		JSONObject jsonObject = JSONFactoryUtil.createJSONObject(
			lines[lines.length - 1]);

		Assert.assertEquals(message, jsonObject.getString("cause"));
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

		Assert.assertEquals(
			expectedTableName, objectJSONObject.getString("tableName"));
		Assert.assertEquals(expectedType, objectJSONObject.getString("type"));
	}

}
/**
 * SPDX-FileCopyrightText: (c) 2026 Liferay, Inc. https://liferay.com
 * SPDX-License-Identifier: LGPL-2.1-or-later OR LicenseRef-Liferay-DXP-EULA-2.0.0-2023-06
 */

package com.liferay.portal.tools.db.migration.importer.jdbc;

import com.liferay.portal.kernel.test.TestInfo;
import com.liferay.portal.kernel.test.util.RandomTestUtil;

import org.junit.Assert;
import org.junit.Test;

import org.postgresql.util.PSQLException;

/**
 * @author István András Dézsi
 */
public class DataSourceFactoryUtilTest {

	@Test
	@TestInfo("LPD-118479")
	public void testInitDataSource() throws Exception {
		_testInitDataSource("db2_archive");
		_testInitDataSource("mariadb_import");
		_testInitDataSource("oracle_import");
	}

	private void _testInitDataSource(String databaseName) throws Exception {
		try {
			DataSourceFactoryUtil.initDataSource(
				"jdbc:postgresql://localhost:1/" + databaseName,
				RandomTestUtil.randomString(), RandomTestUtil.randomString());

			Assert.fail();
		}
		catch (Exception exception) {
			Assert.assertTrue(exception.getCause() instanceof PSQLException);
		}
	}

}
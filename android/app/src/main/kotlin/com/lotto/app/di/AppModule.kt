package com.lotto.app.di

import android.content.Context
import com.lotto.data.backup.SafBackupService
import com.lotto.data.db.LottoRepositoryImpl
import com.lotto.data.db.SqliteConnectionFactory
import com.lotto.data.excel.LegacyXlsmImporterImpl
import com.lotto.data.pdf.ReportExporterImpl
import com.lotto.domain.repository.BackupService
import com.lotto.domain.repository.LegacyXlsmImporter
import com.lotto.domain.repository.LottoRepository
import com.lotto.domain.repository.ReportExporter
import com.lotto.domain.service.ConfirmationTokenService
import com.lotto.domain.service.CustomerLedgerEngine
import com.lotto.domain.service.NumberExpansionService
import com.lotto.domain.service.PrizeSettlementEngine
import com.lotto.domain.service.RiskCutEngine
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideSqliteFactory(@ApplicationContext context: Context): SqliteConnectionFactory =
        SqliteConnectionFactory(context)

    @Provides
    @Singleton
    fun provideLottoRepository(factory: SqliteConnectionFactory): LottoRepository =
        LottoRepositoryImpl(factory)

    @Provides
    @Singleton
    fun provideBackupService(
        @ApplicationContext context: Context,
        factory: SqliteConnectionFactory,
        repository: LottoRepository,
    ): BackupService = SafBackupService(context, factory, repository)

    @Provides
    @Singleton
    fun provideLegacyXlsmImporter(
        @ApplicationContext context: Context,
        repository: LottoRepository,
    ): LegacyXlsmImporter = LegacyXlsmImporterImpl(context, repository)

    @Provides
    @Singleton
    fun provideReportExporter(): ReportExporter = ReportExporterImpl()

    @Provides
    @Singleton
    fun provideNumberExpansionService(): NumberExpansionService = NumberExpansionService()

    @Provides
    @Singleton
    fun provideRiskCutEngine(): RiskCutEngine = RiskCutEngine()

    @Provides
    @Singleton
    fun providePrizeSettlementEngine(): PrizeSettlementEngine = PrizeSettlementEngine()

    @Provides
    @Singleton
    fun provideCustomerLedgerEngine(): CustomerLedgerEngine = CustomerLedgerEngine()

    @Provides
    @Singleton
    fun provideConfirmationTokenService(): ConfirmationTokenService = ConfirmationTokenService()
}

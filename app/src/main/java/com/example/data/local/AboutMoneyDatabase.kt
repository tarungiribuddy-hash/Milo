package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.domain.model.AccountType
import com.example.domain.model.BudgetPeriod
import com.example.domain.model.ParseConfidence
import com.example.domain.model.ReviewState
import com.example.domain.model.SplitMethod
import com.example.domain.model.TransactionDirection
import com.example.domain.model.TransactionKind
import com.example.domain.model.TransactionSource
import com.example.domain.model.TransactionStatus

class FinanceTypeConverters {
    @TypeConverter fun fromDirection(v: TransactionDirection): String = v.name
    @TypeConverter fun toDirection(v: String): TransactionDirection = TransactionDirection.valueOf(v)

    @TypeConverter fun fromKind(v: TransactionKind): String = v.name
    @TypeConverter fun toKind(v: String): TransactionKind = TransactionKind.valueOf(v)

    @TypeConverter fun fromStatus(v: TransactionStatus): String = v.name
    @TypeConverter fun toStatus(v: String): TransactionStatus = TransactionStatus.valueOf(v)

    @TypeConverter fun fromSource(v: TransactionSource): String = v.name
    @TypeConverter fun toSource(v: String): TransactionSource = TransactionSource.valueOf(v)

    @TypeConverter fun fromConfidence(v: ParseConfidence): String = v.name
    @TypeConverter fun toConfidence(v: String): ParseConfidence = ParseConfidence.valueOf(v)

    @TypeConverter fun fromAccountType(v: AccountType): String = v.name
    @TypeConverter fun toAccountType(v: String): AccountType = AccountType.valueOf(v)

    @TypeConverter fun fromBudgetPeriod(v: BudgetPeriod): String = v.name
    @TypeConverter fun toBudgetPeriod(v: String): BudgetPeriod = BudgetPeriod.valueOf(v)

    @TypeConverter fun fromSplitMethod(v: SplitMethod): String = v.name
    @TypeConverter fun toSplitMethod(v: String): SplitMethod = SplitMethod.valueOf(v)

    @TypeConverter fun fromReviewState(v: ReviewState): String = v.name
    @TypeConverter fun toReviewState(v: String): ReviewState = ReviewState.valueOf(v)
}

@Database(
    entities = [
        TransactionEntity::class,
        AccountEntity::class,
        BudgetEntity::class,
        SplitEntity::class,
        IntakeRecordEntity::class
    ],
    version = 2,
    exportSchema = false
)
@TypeConverters(FinanceTypeConverters::class)
abstract class AboutMoneyDatabase : RoomDatabase() {
    abstract fun transactionDao(): TransactionDao
    abstract fun accountDao(): AccountDao
    abstract fun budgetDao(): BudgetDao
    abstract fun splitDao(): SplitDao
    abstract fun intakeRecordDao(): IntakeRecordDao

    companion object {
        @Volatile private var INSTANCE: AboutMoneyDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_transactionDateMillis` ON `transactions` (`transactionDateMillis`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_isDraft` ON `transactions` (`isDraft`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_budgets_yearMonth` ON `budgets` (`yearMonth`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_intake_records_textHash` ON `intake_records` (`textHash`)")
            }
        }

        fun getInstance(context: Context): AboutMoneyDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AboutMoneyDatabase::class.java,
                    "aboutmoney_local.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .fallbackToDestructiveMigrationOnDowngrade(true)
                    .build()
                    .also { INSTANCE = it }
            }
    }
}

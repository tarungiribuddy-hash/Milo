package com.example.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface TransactionDao {
    @Query("SELECT * FROM transactions ORDER BY COALESCE(transactionDateMillis, createdAtMillis) DESC")
    fun observeAll(): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions WHERE isDraft = 0 ORDER BY COALESCE(transactionDateMillis, createdAtMillis) DESC")
    fun observeCommitted(): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions WHERE isDraft = 1 ORDER BY createdAtMillis DESC")
    fun observeDrafts(): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): TransactionEntity?

    @Query("SELECT * FROM transactions ORDER BY createdAtMillis DESC LIMIT 200")
    suspend fun getRecentSnapshot(): List<TransactionEntity>

    @Query("SELECT * FROM transactions ORDER BY COALESCE(transactionDateMillis, createdAtMillis) DESC")
    suspend fun getAllSnapshot(): List<TransactionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(transaction: TransactionEntity)

    @Update
    suspend fun update(transaction: TransactionEntity)

    @Query("DELETE FROM transactions WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM transactions")
    suspend fun deleteAll()
}

@Dao
interface AccountDao {
    @Query("SELECT * FROM accounts WHERE isActive = 1 ORDER BY createdAtMillis ASC")
    fun observeActive(): Flow<List<AccountEntity>>

    @Query("SELECT * FROM accounts ORDER BY createdAtMillis ASC")
    fun observeAll(): Flow<List<AccountEntity>>

    @Query("SELECT * FROM accounts ORDER BY createdAtMillis ASC")
    suspend fun getAllSnapshot(): List<AccountEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(account: AccountEntity)

    @Query("DELETE FROM accounts WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface BudgetDao {
    @Query("SELECT * FROM budgets ORDER BY yearMonth DESC, category ASC")
    fun observeAll(): Flow<List<BudgetEntity>>

    @Query("SELECT * FROM budgets WHERE yearMonth = :yearMonth ORDER BY category ASC")
    fun observeForMonth(yearMonth: String): Flow<List<BudgetEntity>>

    @Query("SELECT * FROM budgets WHERE yearMonth = :yearMonth")
    suspend fun getForMonthSnapshot(yearMonth: String): List<BudgetEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(budget: BudgetEntity)

    @Query("DELETE FROM budgets WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface SplitDao {
    @Query("SELECT * FROM splits ORDER BY createdAtMillis DESC")
    fun observeAll(): Flow<List<SplitEntity>>

    @Query("SELECT * FROM splits ORDER BY createdAtMillis DESC LIMIT 1")
    suspend fun getLatestSnapshot(): SplitEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(split: SplitEntity)

    @Query("DELETE FROM splits WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface IntakeRecordDao {
    @Query("SELECT * FROM intake_records ORDER BY createdAtMillis DESC")
    fun observeAll(): Flow<List<IntakeRecordEntity>>

    @Query("SELECT * FROM intake_records WHERE textHash = :hash LIMIT 1")
    suspend fun findByHash(hash: String): IntakeRecordEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(record: IntakeRecordEntity)

    @Query("DELETE FROM intake_records WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM intake_records")
    suspend fun deleteAll()
}

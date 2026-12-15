package com.tradedash

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication

@SpringBootApplication
class TradeDashApplication

fun main(args: Array<String>) {
    runApplication<TradeDashApplication>(*args)
}
